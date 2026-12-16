#!/usr/bin/env bash
# Creates or updates the Elastic Beanstalk environment of QA or PROD (GPW-139, GPW-196). Run it in
# AWS CloudShell (us-east-1) of the team account, the one that holds the CloudFront distribution of
# GPW-138:
#
#   bash create-environment.sh qa      # live-auctions-api-qa, images tagged qa
#   bash create-environment.sh prod    # live-auctions-prod, images tagged prod (built from main)
#
# Running it again skips what already exists and only refreshes the deploy role, the allowed
# origins and, in PROD, HTTPS (GPW-121: port 443 and the TLS_DOMAIN property that turns on the
# Let's Encrypt certificate of the edge container). It never prints the database password or the
# JWT key: both are generated here and stored only as environment properties of the Beanstalk
# environment.
# Teardown: infra/beanstalk/README.md
set -euo pipefail

TARGET=${1:-}
case "$TARGET" in
  qa)
    ENV_NAME=live-auctions-api-qa
    GITHUB_ENVIRONMENT=qa
    DEPLOY_ROLE=live-auctions-web-qa-deploy
    EXTRA_ORIGINS=https://d3c4b42o70et93.cloudfront.net
    DOCS_ENABLED=true
    # QA is served over HTTPS by CloudFront (GPW-138), so its Beanstalk host name stays on HTTP.
    HTTPS=false
    ;;
  prod)
    ENV_NAME=live-auctions-prod
    GITHUB_ENVIRONMENT=production
    DEPLOY_ROLE=live-auctions-prod-deploy
    EXTRA_ORIGINS=
    # Swagger UI stays off in PROD until PROD serves HTTPS (GPW-167, GPW-121).
    DOCS_ENABLED=false
    # HTTPS on the Beanstalk host name with a Let's Encrypt certificate (GPW-121).
    HTTPS=true
    ;;
  *) echo "Usage: bash create-environment.sh qa|prod" >&2; exit 2 ;;
esac

REGION=us-east-1
APP=live-auctions
INSTANCE_TYPE=t3.small
SERVICE_ROLE=aws-elasticbeanstalk-service-role
INSTANCE_ROLE=aws-elasticbeanstalk-ec2-role
FIRST_VERSION=initial-$TARGET
REPOSITORY=jeyby99/subastas-en-vivo
# The Android (Capacitor) and Windows (Electron) apps call the API from these origins.
APP_ORIGINS=https://localhost,app://web
BUNDLE_URL=https://raw.githubusercontent.com/$REPOSITORY/${BRANCH:-dev}/infra/beanstalk
EDGE_FILES="start.sh renew.sh http.conf.template https.conf.template proxy.conf"

export AWS_DEFAULT_REGION=$REGION AWS_PAGER=""
account=$(aws sts get-caller-identity --query Account --output text)
env_arn="arn:aws:elasticbeanstalk:$REGION:$account:environment/$APP/$ENV_NAME"

echo "1/8 Service role: Beanstalk uses it to watch the health and apply platform updates"
if ! aws iam get-role --role-name "$SERVICE_ROLE" > /dev/null 2>&1; then
  aws iam create-role --role-name "$SERVICE_ROLE" --assume-role-policy-document '{
    "Version": "2012-10-17",
    "Statement": [{"Effect": "Allow", "Principal": {"Service": "elasticbeanstalk.amazonaws.com"},
      "Action": "sts:AssumeRole", "Condition": {"StringEquals": {"sts:ExternalId": "elasticbeanstalk"}}}]
  }' > /dev/null
  aws iam attach-role-policy --role-name "$SERVICE_ROLE" \
    --policy-arn arn:aws:iam::aws:policy/service-role/AWSElasticBeanstalkEnhancedHealth
  aws iam attach-role-policy --role-name "$SERVICE_ROLE" \
    --policy-arn arn:aws:iam::aws:policy/AWSElasticBeanstalkManagedUpdatesCustomerRolePolicy
fi

echo "2/8 Instance profile: the EC2 server uses it to send logs and health data"
if ! aws iam get-role --role-name "$INSTANCE_ROLE" > /dev/null 2>&1; then
  aws iam create-role --role-name "$INSTANCE_ROLE" --assume-role-policy-document '{
    "Version": "2012-10-17",
    "Statement": [{"Effect": "Allow", "Principal": {"Service": "ec2.amazonaws.com"}, "Action": "sts:AssumeRole"}]
  }' > /dev/null
  aws iam attach-role-policy --role-name "$INSTANCE_ROLE" \
    --policy-arn arn:aws:iam::aws:policy/AWSElasticBeanstalkWebTier
fi
if ! aws iam get-instance-profile --instance-profile-name "$INSTANCE_ROLE" > /dev/null 2>&1; then
  aws iam create-instance-profile --instance-profile-name "$INSTANCE_ROLE" > /dev/null
  aws iam add-role-to-instance-profile --instance-profile-name "$INSTANCE_ROLE" --role-name "$INSTANCE_ROLE"
  sleep 15 # IAM changes take a few seconds to reach EC2
fi

echo "3/8 Bucket where Beanstalk keeps the application versions"
bucket=$(aws elasticbeanstalk create-storage-location --query S3Bucket --output text)

echo "4/8 Application $APP"
if [ -z "$(aws elasticbeanstalk describe-applications --application-names "$APP" --query 'Applications[0].ApplicationName' --output text | grep -v None)" ]; then
  aws elasticbeanstalk create-application --application-name "$APP" \
    --description "Live Auctions (GPW-139, GPW-196)" > /dev/null
fi

echo "5/8 First version: the bundle with the images tagged $TARGET"
if [ -z "$(aws elasticbeanstalk describe-application-versions --application-name "$APP" --version-labels "$FIRST_VERSION" --query 'ApplicationVersions[0].VersionLabel' --output text | grep -v None)" ]; then
  work=$(mktemp -d)
  curl -fsSL "$BUNDLE_URL/docker-compose.yml" | sed -e "s|live-auctions-api:qa|live-auctions-api:$TARGET|" \
    -e "s|live-auctions-web:qa|live-auctions-web:$TARGET|" > "$work/docker-compose.yml"
  grep -q "live-auctions-web:$TARGET" "$work/docker-compose.yml"
  mkdir "$work/edge"
  for f in $EDGE_FILES; do curl -fsSL -o "$work/edge/$f" "$BUNDLE_URL/edge/$f"; done
  (cd "$work" && zip -q -r bundle.zip docker-compose.yml edge)
  aws s3 cp "$work/bundle.zip" "s3://$bucket/$APP/$FIRST_VERSION.zip" > /dev/null
  aws elasticbeanstalk create-application-version --application-name "$APP" --version-label "$FIRST_VERSION" \
    --source-bundle "S3Bucket=$bucket,S3Key=$APP/$FIRST_VERSION.zip" \
    --description "Images tagged $TARGET" > /dev/null
  rm -rf "$work"
fi

echo "6/8 Environment $ENV_NAME (single $INSTANCE_TYPE instance with an Elastic IP, no load balancer)"
status=$(aws elasticbeanstalk describe-environments --environment-names "$ENV_NAME" --no-include-deleted \
  --query 'Environments[0].Status' --output text)
if [ "$status" = "None" ]; then
  stack=$(aws elasticbeanstalk list-available-solution-stacks \
    --query "SolutionStacks[?starts_with(@, '64bit Amazon Linux 2023') && ends_with(@, 'running Docker')] | [0]" --output text)
  echo "   Platform: $stack"
  settings=$(mktemp)
  chmod 600 "$settings"
  # The secrets go from openssl straight into the settings file, which is deleted right after.
  POSTGRES_PASSWORD=$(openssl rand -hex 24) APP_JWT_SECRET=$(openssl rand -base64 48 | tr -d '\n') \
  INSTANCE_ROLE=$INSTANCE_ROLE SERVICE_ROLE=$SERVICE_ROLE INSTANCE_TYPE=$INSTANCE_TYPE \
  CORS_ORIGINS=$APP_ORIGINS${EXTRA_ORIGINS:+,$EXTRA_ORIGINS} DOCS_ENABLED=$DOCS_ENABLED \
  python3 - > "$settings" <<'PY'
import json, os
def opt(namespace, name, value):
    return {"Namespace": namespace, "OptionName": name, "Value": value}
props = "aws:elasticbeanstalk:application:environment"
print(json.dumps([
    opt("aws:elasticbeanstalk:environment", "EnvironmentType", "SingleInstance"),
    opt("aws:elasticbeanstalk:environment", "ServiceRole", os.environ["SERVICE_ROLE"]),
    opt("aws:autoscaling:launchconfiguration", "IamInstanceProfile", os.environ["INSTANCE_ROLE"]),
    # IMDSv2 only; it also makes Beanstalk use a launch template, which new accounts require.
    opt("aws:autoscaling:launchconfiguration", "DisableIMDSv1", "true"),
    opt("aws:ec2:instances", "InstanceTypes", os.environ["INSTANCE_TYPE"]),
    opt("aws:elasticbeanstalk:healthreporting:system", "SystemType", "enhanced"),
    opt("aws:elasticbeanstalk:managedactions", "ManagedActionsEnabled", "false"),
    opt(props, "POSTGRES_DB", "live_auctions"),
    opt(props, "POSTGRES_USER", "live_auctions"),
    opt(props, "POSTGRES_PASSWORD", os.environ["POSTGRES_PASSWORD"]),
    opt(props, "APP_JWT_SECRET", os.environ["APP_JWT_SECRET"]),
    opt(props, "APP_CORS_ALLOWED_ORIGINS", os.environ["CORS_ORIGINS"]),
    opt(props, "APP_DOCS_ENABLED", os.environ["DOCS_ENABLED"]),
]))
PY
  aws elasticbeanstalk create-environment --application-name "$APP" --environment-name "$ENV_NAME" \
    --cname-prefix "$ENV_NAME" --solution-stack-name "$stack" --version-label "$FIRST_VERSION" \
    --tags Key=project,Value=live-auctions "Key=env,Value=$TARGET" \
    --option-settings "file://$settings" > /dev/null
  rm -f "$settings"
  echo "   Creating (5 to 10 minutes)..."
fi
aws elasticbeanstalk wait environment-exists --environment-names "$ENV_NAME"

echo "7/8 Allowed origins (the Elastic IP, the Android and Windows apps, CloudFront for QA, HTTPS for PROD)"
read -r ip cname < <(aws elasticbeanstalk describe-environments --environment-names "$ENV_NAME" \
  --query 'Environments[0].[EndpointURL,CNAME]' --output text)
if [ "$HTTPS" = true ]; then
  tls_domain=$cname
  # The browser sends Origin https://<host name>, while the API sees http:// behind the edge container.
  origins="http://$ip,https://$tls_domain${EXTRA_ORIGINS:+,$EXTRA_ORIGINS},$APP_ORIGINS"
else
  tls_domain=
  origins="http://$ip${EXTRA_ORIGINS:+,$EXTRA_ORIGINS},$APP_ORIGINS"
fi
if [ "$HTTPS" = true ]; then
  # Port 443 on the security group of the instance, opened before HTTPS is turned on; port 80 is
  # already open (Let's Encrypt checks it there).
  sg=$(aws ec2 describe-security-groups --query 'SecurityGroups[0].GroupId' --output text \
    --filters "Name=tag:elasticbeanstalk:environment-name,Values=$ENV_NAME")
  case "$sg" in sg-*) ;; *) echo "No security group found for $ENV_NAME" >&2; exit 1 ;; esac
  if [ "$(aws ec2 describe-security-groups --group-ids "$sg" --output text --query \
      "SecurityGroups[0].IpPermissions[?FromPort==\`443\`] | length(@)")" = 0 ]; then
    aws ec2 authorize-security-group-ingress --group-id "$sg" --ip-permissions \
      '[{"IpProtocol": "tcp", "FromPort": 443, "ToPort": 443, "IpRanges": [{"CidrIp": "0.0.0.0/0", "Description": "HTTPS (GPW-121)"}]}]' > /dev/null
  fi
fi
read -r current_origins current_tls < <(aws elasticbeanstalk describe-configuration-settings \
  --application-name "$APP" --environment-name "$ENV_NAME" --output text --query \
  "ConfigurationSettings[0].[OptionSettings[?OptionName=='APP_CORS_ALLOWED_ORIGINS'].Value | [0], OptionSettings[?OptionName=='TLS_DOMAIN'].Value | [0]]")
[ "$current_tls" = None ] && current_tls=
if [ "$current_origins" != "$origins" ] || [ "$current_tls" != "$tls_domain" ]; then
  # JSON, because the value has commas that the CLI shorthand would split.
  props="aws:elasticbeanstalk:application:environment"
  settings="{\"Namespace\": \"$props\", \"OptionName\": \"APP_CORS_ALLOWED_ORIGINS\", \"Value\": \"$origins\"}"
  if [ -n "$tls_domain" ]; then
    settings="$settings, {\"Namespace\": \"$props\", \"OptionName\": \"TLS_DOMAIN\", \"Value\": \"$tls_domain\"}"
  fi
  aws elasticbeanstalk update-environment --environment-name "$ENV_NAME" --option-settings "[$settings]" > /dev/null
  aws elasticbeanstalk wait environment-updated --environment-names "$ENV_NAME"
fi
[ -n "$tls_domain" ] && echo "   HTTPS: https://$tls_domain (the certificate arrives a few minutes after the update)"

echo "8/8 GitHub deploy role $DEPLOY_ROLE: trusted only by the $GITHUB_ENVIRONMENT environment, deploys only $ENV_NAME"
if ! aws iam get-role --role-name "$DEPLOY_ROLE" > /dev/null 2>&1; then
  # The repository uses GitHub's immutable OIDC subject (owner and repository IDs); both forms are
  # accepted, as in the QA role (infra/aws/cloudfront/README.md, Deployment).
  owner_id=$(curl -fsSL "https://api.github.com/repos/$REPOSITORY" | python3 -c 'import json,sys; print(json.load(sys.stdin)["owner"]["id"])')
  repo_id=$(curl -fsSL "https://api.github.com/repos/$REPOSITORY" | python3 -c 'import json,sys; print(json.load(sys.stdin)["id"])')
  owner=${REPOSITORY%/*} name=${REPOSITORY#*/}
  aws iam create-role --role-name "$DEPLOY_ROLE" --description "GitHub Actions deploys $ENV_NAME (GPW-196)" \
    --assume-role-policy-document "{
    \"Version\": \"2012-10-17\",
    \"Statement\": [{\"Effect\": \"Allow\",
      \"Principal\": {\"Federated\": \"arn:aws:iam::$account:oidc-provider/token.actions.githubusercontent.com\"},
      \"Action\": \"sts:AssumeRoleWithWebIdentity\",
      \"Condition\": {
        \"StringEquals\": {\"token.actions.githubusercontent.com:aud\": \"sts.amazonaws.com\"},
        \"StringLike\": {\"token.actions.githubusercontent.com:sub\": [
          \"repo:$REPOSITORY:environment:$GITHUB_ENVIRONMENT\",
          \"repo:$owner@$owner_id/$name@$repo_id:environment:$GITHUB_ENVIRONMENT\"]}}}]
  }" > /dev/null
fi
aws iam attach-role-policy --role-name "$DEPLOY_ROLE" \
  --policy-arn arn:aws:iam::aws:policy/AdministratorAccess-AWSElasticBeanstalk
# The managed policy reaches every environment; this keeps each role on its own environment.
aws iam put-role-policy --role-name "$DEPLOY_ROLE" --policy-name only-own-beanstalk-environment \
  --policy-document "{
  \"Version\": \"2012-10-17\",
  \"Statement\": [{\"Sid\": \"OnlyOwnEnvironment\", \"Effect\": \"Deny\",
    \"Action\": [\"elasticbeanstalk:CreateEnvironment\", \"elasticbeanstalk:UpdateEnvironment\",
      \"elasticbeanstalk:TerminateEnvironment\", \"elasticbeanstalk:RebuildEnvironment\",
      \"elasticbeanstalk:RestartAppServer\", \"elasticbeanstalk:SwapEnvironmentCNAMEs\"],
    \"NotResource\": \"$env_arn\"}]
}"

aws elasticbeanstalk describe-environments --environment-names "$ENV_NAME" \
  --query 'Environments[0].{IP:EndpointURL,URL:CNAME,Health:Health,Status:Status,Version:VersionLabel}' --output table
echo "Account $account, versions in s3://$bucket"
