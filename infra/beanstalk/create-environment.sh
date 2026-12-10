#!/usr/bin/env bash
# Creates the Elastic Beanstalk environment of the QA API (GPW-139). Run it once in AWS CloudShell
# (us-east-1) of the account that holds the CloudFront distribution of GPW-138:
#
#   bash create-environment.sh
#
# Running it again skips what already exists. It never prints the database password or the JWT key:
# both are generated here and stored only as environment properties of the Beanstalk environment.
# Teardown: infra/beanstalk/README.md
set -euo pipefail

REGION=us-east-1
APP=live-auctions
ENV_NAME=live-auctions-api-qa
CORS_ORIGIN=https://d3c4b42o70et93.cloudfront.net
DEPLOY_ROLE=live-auctions-web-qa-deploy
SERVICE_ROLE=aws-elasticbeanstalk-service-role
INSTANCE_ROLE=aws-elasticbeanstalk-ec2-role
FIRST_VERSION=initial-qa
COMPOSE_URL=https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/${BRANCH:-dev}/infra/beanstalk/docker-compose.yml

export AWS_DEFAULT_REGION=$REGION
account=$(aws sts get-caller-identity --query Account --output text)

echo "1/7 Service role: Beanstalk uses it to watch the health and apply platform updates"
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

echo "2/7 Instance profile: the EC2 server uses it to send logs and health data"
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

echo "3/7 Bucket where Beanstalk keeps the application versions"
bucket=$(aws elasticbeanstalk create-storage-location --query S3Bucket --output text)

echo "4/7 Application $APP"
if [ -z "$(aws elasticbeanstalk describe-applications --application-names "$APP" --query 'Applications[0].ApplicationName' --output text | grep -v None)" ]; then
  aws elasticbeanstalk create-application --application-name "$APP" \
    --description "Live Auctions API (GPW-139)" > /dev/null
fi

echo "5/7 First version: the bundle with the image tagged qa"
if [ -z "$(aws elasticbeanstalk describe-application-versions --application-name "$APP" --version-labels "$FIRST_VERSION" --query 'ApplicationVersions[0].VersionLabel' --output text | grep -v None)" ]; then
  work=$(mktemp -d)
  curl -fsSL "$COMPOSE_URL" -o "$work/docker-compose.yml"
  (cd "$work" && zip -q bundle.zip docker-compose.yml)
  aws s3 cp "$work/bundle.zip" "s3://$bucket/$APP/$FIRST_VERSION.zip" > /dev/null
  aws elasticbeanstalk create-application-version --application-name "$APP" --version-label "$FIRST_VERSION" \
    --source-bundle "S3Bucket=$bucket,S3Key=$APP/$FIRST_VERSION.zip" > /dev/null
  rm -rf "$work"
fi

echo "6/7 Environment $ENV_NAME (single t3.micro instance, no load balancer)"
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
  INSTANCE_ROLE=$INSTANCE_ROLE SERVICE_ROLE=$SERVICE_ROLE CORS_ORIGIN=$CORS_ORIGIN \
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
    opt("aws:ec2:instances", "InstanceTypes", "t3.micro"),
    opt("aws:elasticbeanstalk:healthreporting:system", "SystemType", "enhanced"),
    opt("aws:elasticbeanstalk:managedactions", "ManagedActionsEnabled", "false"),
    opt(props, "POSTGRES_DB", "live_auctions"),
    opt(props, "POSTGRES_USER", "live_auctions"),
    opt(props, "POSTGRES_PASSWORD", os.environ["POSTGRES_PASSWORD"]),
    opt(props, "APP_JWT_SECRET", os.environ["APP_JWT_SECRET"]),
    opt(props, "APP_CORS_ALLOWED_ORIGINS", os.environ["CORS_ORIGIN"]),
]))
PY
  aws elasticbeanstalk create-environment --application-name "$APP" --environment-name "$ENV_NAME" \
    --cname-prefix "$ENV_NAME" --solution-stack-name "$stack" --version-label "$FIRST_VERSION" \
    --tags Key=project,Value=live-auctions Key=env,Value=qa \
    --option-settings "file://$settings" > /dev/null
  rm -f "$settings"
  echo "   Creating (5 to 10 minutes)..."
fi
aws elasticbeanstalk wait environment-exists --environment-names "$ENV_NAME"

echo "7/7 Let the GitHub deploy role of GPW-138 deploy new versions"
aws iam attach-role-policy --role-name "$DEPLOY_ROLE" \
  --policy-arn arn:aws:iam::aws:policy/AdministratorAccess-AWSElasticBeanstalk

aws elasticbeanstalk describe-environments --environment-names "$ENV_NAME" \
  --query 'Environments[0].{URL:CNAME,Health:Health,Status:Status,Version:VersionLabel}' --output table
echo "Account $account, versions in s3://$bucket"
