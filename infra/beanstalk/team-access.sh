#!/usr/bin/env bash
# Team access to QA and PROD without sharing the account (GPW-196). Run it in AWS CloudShell
# (us-east-1) of the team account:
#
#   bash team-access.sh                 # creates or refreshes the group and its policies
#   bash team-access.sh add <user-name> # also creates an IAM user in the group (console only)
#
# A teammate signs in with their own IAM user, sets their own password on the first sign-in and must
# turn on MFA before anything else works. They can check health and logs and restart the app of the
# two environments, read the web bucket and invalidate the CloudFront cache. They cannot change or
# terminate an environment, touch IAM or see billing. They cannot read the environment properties
# either (database password, JWT and Stripe keys): those stay with the account owner. New versions
# arrive through the pipeline. CloudTrail records every action under their name.
set -euo pipefail

GROUP=live-auctions-devops
REGION=us-east-1
WEB_BUCKET=live-auctions-web-qa-jhon1209
DISTRIBUTION=E1GDJOQNXKQWI5
export AWS_DEFAULT_REGION=$REGION AWS_PAGER=""
account=$(aws sts get-caller-identity --query Account --output text)
envs="\"arn:aws:elasticbeanstalk:$REGION:$account:environment/live-auctions/live-auctions-api-qa\",
      \"arn:aws:elasticbeanstalk:$REGION:$account:environment/live-auctions/live-auctions-prod\""

echo "1/3 Group $GROUP"
aws iam get-group --group-name "$GROUP" > /dev/null 2>&1 || aws iam create-group --group-name "$GROUP" > /dev/null
# Read-only view of Beanstalk and what the console shows with it (instances, events, logs). On its own
# it also shows the environment properties in plain text, so HideTheEnvironmentProperties denies that.
aws iam attach-group-policy --group-name "$GROUP" --policy-arn arn:aws:iam::aws:policy/AWSElasticBeanstalkReadOnly

echo "2/3 What the group may change"
aws iam put-group-policy --group-name "$GROUP" --policy-name operate-live-auctions --policy-document "{
  \"Version\": \"2012-10-17\",
  \"Statement\": [
    {\"Sid\": \"OperateTheTwoEnvironments\", \"Effect\": \"Allow\",
     \"Action\": [\"elasticbeanstalk:RestartAppServer\",
       \"elasticbeanstalk:RequestEnvironmentInfo\", \"elasticbeanstalk:RetrieveEnvironmentInfo\"],
     \"Resource\": [$envs]},
    {\"Sid\": \"ReadTheWebBucket\", \"Effect\": \"Allow\",
     \"Action\": [\"s3:ListBucket\", \"s3:GetObject\"],
     \"Resource\": [\"arn:aws:s3:::$WEB_BUCKET\", \"arn:aws:s3:::$WEB_BUCKET/*\"]},
    {\"Sid\": \"SeeAndRefreshCloudFront\", \"Effect\": \"Allow\",
     \"Action\": [\"cloudfront:GetDistribution\", \"cloudfront:GetDistributionConfig\",
       \"cloudfront:ListInvalidations\", \"cloudfront:GetInvalidation\", \"cloudfront:CreateInvalidation\"],
     \"Resource\": \"arn:aws:cloudfront::$account:distribution/$DISTRIBUTION\"},
    {\"Sid\": \"ListForTheConsole\", \"Effect\": \"Allow\",
     \"Action\": [\"cloudfront:ListDistributions\", \"s3:ListAllMyBuckets\"], \"Resource\": \"*\"},
    {\"Sid\": \"NoChangeOrTerminate\", \"Effect\": \"Deny\",
     \"Action\": [\"elasticbeanstalk:UpdateEnvironment\", \"elasticbeanstalk:TerminateEnvironment\",
       \"elasticbeanstalk:DeleteApplication\", \"elasticbeanstalk:RebuildEnvironment\"], \"Resource\": \"*\"},
    {\"Sid\": \"HideTheEnvironmentProperties\", \"Effect\": \"Deny\",
     \"Action\": [\"elasticbeanstalk:DescribeConfigurationSettings\", \"cloudformation:GetTemplate\",
       \"cloudformation:DescribeStacks\", \"cloudformation:DescribeStackResource\", \"cloudtrail:LookupEvents\"],
     \"Resource\": \"*\"},
    {\"Sid\": \"HideTheSavedConfigurations\", \"Effect\": \"Deny\",
     \"Action\": [\"s3:GetObject\", \"s3:GetObjectVersion\"],
     \"Resource\": \"arn:aws:s3:::elasticbeanstalk-*/resources/templates/*\"}
  ]
}"

echo "3/3 Own password and MFA; nothing else works until MFA is on"
# A user manages only their own MFA device, so the device must be named like the user.
aws iam put-group-policy --group-name "$GROUP" --policy-name own-credentials-and-mfa --policy-document '{
  "Version": "2012-10-17",
  "Statement": [
    {"Sid": "ManageOwnPasswordAndMfa", "Effect": "Allow",
     "Action": ["iam:ChangePassword", "iam:GetUser",
       "iam:CreateVirtualMFADevice", "iam:EnableMFADevice", "iam:ListMFADevices",
       "iam:ResyncMFADevice"],
     "Resource": ["arn:aws:iam::*:user/${aws:username}", "arn:aws:iam::*:mfa/${aws:username}"]},
    {"Sid": "ListForTheSignInPages", "Effect": "Allow",
     "Action": ["iam:GetAccountPasswordPolicy", "iam:ListVirtualMFADevices"], "Resource": "*"},
    {"Sid": "DenyEverythingElseWithoutMfa", "Effect": "Deny",
     "NotAction": ["iam:ChangePassword", "iam:GetAccountPasswordPolicy", "iam:GetUser",
       "iam:CreateVirtualMFADevice", "iam:EnableMFADevice", "iam:ListMFADevices",
       "iam:ResyncMFADevice", "iam:ListVirtualMFADevices", "sts:GetSessionToken"],
     "Resource": "*",
     "Condition": {"BoolIfExists": {"aws:MultiFactorAuthPresent": "false"}}}
  ]
}'

if [ "${1:-}" = "add" ]; then
  user=${2:?Usage: bash team-access.sh add <user-name>}
  aws iam get-user --user-name "$user" > /dev/null 2>&1 || aws iam create-user --user-name "$user" \
    --tags Key=project,Value=live-auctions > /dev/null
  aws iam add-user-to-group --user-name "$user" --group-name "$GROUP"
  # A one-time password the teammate must change on the first sign-in. It is shown once, here only:
  # hand it over in person or by a private message, never in the repository, Jira or the team chat.
  if ! aws iam get-login-profile --user-name "$user" > /dev/null 2>&1; then
    first=$(openssl rand -base64 18)
    aws iam create-login-profile --user-name "$user" --password "$first" --password-reset-required > /dev/null
    echo "Sign-in page: https://$account.signin.aws.amazon.com/console  user: $user"
    echo "One-time password (changed on the first sign-in): $first"
    echo "MFA: name the device $user, the same as the user, or AWS denies it."
  fi
fi
echo "Group $GROUP ready: $(aws iam get-group --group-name "$GROUP" --query 'length(Users)' --output text) user(s)"
