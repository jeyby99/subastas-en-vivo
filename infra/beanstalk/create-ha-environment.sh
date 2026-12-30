#!/usr/bin/env bash
# Creates the environment of QA or PROD with two instances behind a load balancer (GPW-200, GPW-199),
# next to the current one, which keeps serving and does not change. The account owner runs it in AWS
# CloudShell (us-east-1), after create-data-services.sh:
#
#   bash create-ha-environment.sh qa            # shows what is missing and the cost; creates nothing
#   bash create-ha-environment.sh qa --apply    # creates it (10 to 15 minutes)
#
# Run it again when the certificate is issued: it adds HTTPS to the load balancer. The new environment
# gets the properties of the current one (keys of JWT, Stripe, Sentry...). They are never printed.
set -euo pipefail
umask 077

TARGET=${1:-} MODE=${2:-}
case "$TARGET" in
  qa) CURRENT=live-auctions-api-qa DOMAIN=grupo2qa.programacionwebuce.net ;;
  prod) CURRENT=live-auctions-prod DOMAIN=grupo2prod.programacionwebuce.net ;;
  *) TARGET= ;;
esac
if [ -z "$TARGET" ] || { [ -n "$MODE" ] && [ "$MODE" != --apply ]; }; then
  echo "Usage: bash create-ha-environment.sh qa|prod [--apply]" >&2
  exit 2
fi
export AWS_DEFAULT_REGION=us-east-1 AWS_PAGER=""

APP=live-auctions
DATA=live-auctions-$TARGET
NAME=live-auctions-$TARGET-ha
ROLE=live-auctions-$TARGET-server
INSTANCE_TYPE=t3.small
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
stop() { echo "$1" >&2; exit 1; }

# Prints the answer, or nothing when what it asks for does not exist. Any other error stops the script.
find_one() {
  local answer
  if answer=$("$@" --output text 2> "$work/error"); then
    [ "$answer" = None ] || echo "$answer"
  elif ! grep -qE 'NotFound|NoSuchEntity' "$work/error"; then
    cat "$work/error" >&2
    return 1
  fi
}
environment() { # environment <name> <field>
  find_one aws elasticbeanstalk describe-environments --environment-names "$1" --no-include-deleted \
    --query "Environments[0].$2"
}

echo "What it needs"
version=$(environment "$CURRENT" VersionLabel)
[ -n "$version" ] || stop "  missing: the current environment $CURRENT"
# Its version must already know the load balancer check and a database outside the server.
address=$(environment "$CURRENT" EndpointURL)
curl -fsS -m 10 "http://$address/health/api" 2> /dev/null | grep -q '"status":"UP"' \
  || stop "  missing: /health/api in $CURRENT. Deploy a version with it first"
# Without this, each instance would start its own database, and the bids would be split between them.
bundle=$(aws elasticbeanstalk describe-application-versions --application-name "$APP" --version-labels "$version" \
  --query "ApplicationVersions[0].SourceBundle.join('/', ['s3:/', S3Bucket, S3Key])" --output text)
aws s3 cp --only-show-errors "$bundle" "$work/bundle.zip"
python3 -c 'import sys, zipfile
compose = zipfile.ZipFile(sys.argv[1]).read("docker-compose.yml")
sys.exit(any(name not in compose for name in (b"${SPRING_DATASOURCE_URL:-", b"${APP_VALKEY_URL:-")))' "$work/bundle.zip" \
  || stop "  missing: a version of $CURRENT that can use a database and a cache outside the server. Deploy one first"
echo "  ok: version $version of $CURRENT"
app=$(find_one aws ec2 describe-security-groups --filters "Name=group-name,Values=$DATA-app" \
  --query 'SecurityGroups[0].GroupId')
database=$(find_one aws rds describe-db-instances --db-instance-identifier "$DATA" \
  --query 'DBInstances[0].Endpoint.Address')
cache=$(find_one aws elasticache describe-replication-groups --replication-group-id "$DATA" \
  --query 'ReplicationGroups[0].NodeGroups[0].PrimaryEndpoint.Address')
if [ -z "$app" ] || [ -z "$database" ] || [ -z "$cache" ]; then
  stop "  missing: the database, the cache or their security group. Run create-data-services.sh $TARGET first"
fi
echo "  ok: database and cache $DATA"

echo "Certificate of $DOMAIN (free)"
certificate=$(find_one aws acm list-certificates --query \
  "CertificateSummaryList[?DomainName=='$DOMAIN'] | [0].CertificateArn")
if [ -z "$certificate" ] && [ "$MODE" = --apply ]; then
  certificate=$(aws acm request-certificate --domain-name "$DOMAIN" --validation-method DNS \
    --tags Key=project,Value=live-auctions "Key=env,Value=$TARGET" --query CertificateArn --output text)
  sleep "${ACM_WAIT:-10}" # ACM writes the validation record a few seconds later
fi
issued=
if [ -n "$certificate" ]; then
  state=$(aws acm describe-certificate --certificate-arn "$certificate" --query Certificate.Status --output text)
  echo "  $state"
  if [ "$state" = ISSUED ]; then
    issued=$certificate
  else
    echo "  The instructor adds this record to his Cloudflare zone, as DNS only:"
    aws acm describe-certificate --certificate-arn "$certificate" --output text --query \
      "Certificate.DomainValidationOptions[0].ResourceRecord.[Type, Name, Value]" | sed 's/^/    /'
  fi
else
  echo "  missing"
fi

# The settings of the listener with HTTPS, alone or with the rest.
https='[]'
if [ -n "$issued" ]; then
  https=$(printf '[{"Namespace": "aws:elbv2:listener:443", "OptionName": "%s", "Value": "%s"},' ListenerEnabled true
    printf '{"Namespace": "aws:elbv2:listener:443", "OptionName": "%s", "Value": "%s"},' Protocol HTTPS \
      SSLPolicy ELBSecurityPolicy-TLS13-1-2-2021-06
    printf '{"Namespace": "aws:elbv2:listener:443", "OptionName": "SSLCertificateArns", "Value": "%s"}]' "$issued")
fi

echo "Environment $NAME: two $INSTANCE_TYPE instances in two zones and a load balancer"
status=$(environment "$NAME" Status)
if [ "$MODE" != --apply ]; then
  echo "  ${status:-missing}"
  echo "Cost: about USD 2.07 a day (instances 1.28, load balancer 0.79), from the moment it exists."
  echo "Nothing was created. To go on: bash create-ha-environment.sh $TARGET --apply"
  exit 0
fi

if [ -z "$status" ]; then
  # Not every zone has this type of instance.
  read -ra zones <<< "$(aws ec2 describe-instance-type-offerings --location-type availability-zone \
    --filters "Name=instance-type,Values=$INSTANCE_TYPE" --query 'sort(InstanceTypeOfferings[].Location)' --output text)"
  read -r vpc subnets <<< "$(aws ec2 describe-subnets --filters Name=default-for-az,Values=true \
    "Name=availability-zone,Values=$(IFS=,; echo "${zones[*]}")" --query \
    "sort_by(Subnets, &AvailabilityZone)[:2] | [[0].VpcId, join(',', [].SubnetId)]" --output text)"
  [[ "$subnets" == *,* ]] || stop "The default VPC needs subnets in two zones"

  # The current environments share one role, so a server of QA can write in the backups of PROD. This one
  # belongs to $TARGET. AWS lets a server write in the whole bucket of Beanstalk, where the versions of
  # QA and PROD are; the second statement leaves it only the folder of the logs.
  if [ -z "$(find_one aws iam get-role --role-name "$ROLE" --query Role.RoleName)" ]; then
    aws iam create-role --role-name "$ROLE" --description "Servers of $NAME (GPW-200)" \
      --tags Key=project,Value=live-auctions "Key=env,Value=$TARGET" --assume-role-policy-document '{
      "Version": "2012-10-17",
      "Statement": [{"Effect": "Allow", "Principal": {"Service": "ec2.amazonaws.com"}, "Action": "sts:AssumeRole"}]
    }' > /dev/null
  fi
  aws iam attach-role-policy --role-name "$ROLE" --policy-arn arn:aws:iam::aws:policy/AWSElasticBeanstalkWebTier
  copies=arn:aws:s3:::live-auctions-backups-$(aws sts get-caller-identity --query Account --output text)/$TARGET
  aws iam put-role-policy --role-name "$ROLE" --policy-name "write-only-$TARGET" --policy-document "{
    \"Version\": \"2012-10-17\",
    \"Statement\": [
      {\"Effect\": \"Allow\", \"Action\": \"s3:PutObject\", \"Resource\": [\"$copies/*\", \"$copies-replaced/*\"]},
      {\"Effect\": \"Deny\", \"Action\": \"s3:PutObject\", \"NotResource\": [
        \"$copies/*\", \"$copies-replaced/*\", \"arn:aws:s3:::elasticbeanstalk-*/resources/*\"]}]}"
  if [ -z "$(find_one aws iam get-instance-profile --instance-profile-name "$ROLE" --query InstanceProfile.InstanceProfileName)" ]; then
    aws iam create-instance-profile --instance-profile-name "$ROLE" > /dev/null
  fi
  if [ -z "$(find_one aws iam get-instance-profile --instance-profile-name "$ROLE" --query 'InstanceProfile.Roles[0].RoleName')" ]; then
    aws iam add-role-to-instance-profile --instance-profile-name "$ROLE" --role-name "$ROLE"
    sleep "${IAM_WAIT:-15}" # IAM changes take a few seconds to reach EC2
  fi

  aws elasticbeanstalk describe-configuration-settings --application-name "$APP" --environment-name "$CURRENT" \
    --query 'ConfigurationSettings[0]' --output json > "$work/current.json"
  aws ssm get-parameter --name "/live-auctions/$TARGET/database-password" --with-decryption \
    --query Parameter.Value --output text > "$work/password"
  CNAME=http://$NAME.us-east-1.elasticbeanstalk.com VPC=$vpc SUBNETS=$subnets APP_GROUP=$app HTTPS=$https \
  INSTANCE_TYPE=$INSTANCE_TYPE ROLE=$ROLE URL="jdbc:postgresql://$database:5432/live_auctions?sslmode=require" \
  VALKEY="rediss://$cache:6379" \
  python3 - "$work/current.json" "$work/password" > "$work/settings.json" <<'PY'
import json, os, sys

current = json.load(open(sys.argv[1]))["OptionSettings"]
env = os.environ
PROPERTIES = "aws:elasticbeanstalk:application:environment"

# The properties of the current environment, except the ones of the database inside its server.
own = {"COMPOSE_PROFILES", "BACKUP_TARGET"}
properties = {option["OptionName"]: option.get("Value", "") for option in current
              if option["Namespace"] == PROPERTIES and option["OptionName"] not in own}
if not properties.get("APP_JWT_SECRET"):
    sys.exit("The current environment has no APP_JWT_SECRET")
properties |= {
    "SPRING_DATASOURCE_URL": env["URL"],
    "POSTGRES_DB": "live_auctions",
    "POSTGRES_USER": "live_auctions",
    "POSTGRES_PASSWORD": open(sys.argv[2]).read().strip(),
    "APP_VALKEY_URL": env["VALKEY"],
    # To test it on its own address before the domain moves.
    "APP_CORS_ALLOWED_ORIGINS": properties["APP_CORS_ALLOWED_ORIGINS"] + "," + env["CNAME"],
}
service_role = next(option["Value"] for option in current if option["OptionName"] == "ServiceRole")

settings = {
    "aws:elasticbeanstalk:environment": {
        "EnvironmentType": "LoadBalanced", "LoadBalancerType": "application", "ServiceRole": service_role},
    "aws:ec2:vpc": {"VPCId": env["VPC"], "Subnets": env["SUBNETS"], "ELBSubnets": env["SUBNETS"],
                    "ELBScheme": "public", "AssociatePublicIpAddress": "true"},
    "aws:ec2:instances": {"InstanceTypes": env["INSTANCE_TYPE"]},
    # Beanstalk adds its own group, which lets the load balancer in. This one opens the database.
    "aws:autoscaling:launchconfiguration": {
        "IamInstanceProfile": env["ROLE"], "SecurityGroups": env["APP_GROUP"], "DisableIMDSv1": "true"},
    "aws:autoscaling:asg": {"MinSize": "2", "MaxSize": "2"},
    # One instance at a time, in a release and in a change of configuration.
    "aws:elasticbeanstalk:command": {"DeploymentPolicy": "Rolling", "BatchSizeType": "Fixed", "BatchSize": "1"},
    "aws:autoscaling:updatepolicy:rollingupdate": {
        "RollingUpdateEnabled": "true", "RollingUpdateType": "Health", "MaxBatchSize": "1", "MinInstancesInService": "1"},
    "aws:elbv2:loadbalancer": {"IdleTimeout": "120"},
    "aws:elasticbeanstalk:environment:process:default": {
        "Port": "80", "Protocol": "HTTP", "HealthCheckPath": "/health/api", "HealthCheckInterval": "15",
        "HealthCheckTimeout": "5", "HealthyThresholdCount": "2", "UnhealthyThresholdCount": "2"},
    "aws:elasticbeanstalk:healthreporting:system": {"SystemType": "enhanced"},
    "aws:elasticbeanstalk:managedactions": {"ManagedActionsEnabled": "false"},
    PROPERTIES: properties,
}
print(json.dumps([{"Namespace": namespace, "OptionName": name, "Value": value}
                  for namespace, options in settings.items() for name, value in options.items()]
                 + json.loads(env["HTTPS"])))
PY
  aws elasticbeanstalk create-environment --application-name "$APP" --environment-name "$NAME" \
    --cname-prefix "$NAME" --version-label "$version" --option-settings "file://$work/settings.json" \
    --solution-stack-name "$(environment "$CURRENT" SolutionStackName)" \
    --tags Key=project,Value=live-auctions "Key=env,Value=$TARGET" > /dev/null
  echo "  creating (10 to 15 minutes)..."
elif [ -n "$issued" ] && [ "$(find_one aws elasticbeanstalk describe-configuration-settings \
    --application-name "$APP" --environment-name "$NAME" --query \
    "ConfigurationSettings[0].OptionSettings[?Namespace=='aws:elbv2:listener:443' && OptionName=='SSLCertificateArns'].Value | [0]")" != "$issued" ]; then
  echo "$https" > "$work/https.json"
  aws elasticbeanstalk update-environment --environment-name "$NAME" \
    --option-settings "file://$work/https.json" > /dev/null
  echo "  adding HTTPS to the load balancer..."
else
  echo "  exists: $status"
fi

# Each wait gives up after about 7 minutes.
for try in 1 2 3; do
  if aws elasticbeanstalk wait environment-exists --environment-names "$NAME"; then break; fi
  [ "$try" -lt 3 ] || stop "It is not ready after 20 minutes. Look at its events in the console"
done
cname=$(environment "$NAME" CNAME)
curl -fsS --retry 10 --retry-delay 6 --retry-all-errors "http://$cname/health/api" | grep -q '"status":"UP"' \
  || stop "http://$cname/health/api does not answer: look at the events and the logs"
echo "Ready: http://$cname. Its database is empty until the data is copied, and the domain still points to $CURRENT."
