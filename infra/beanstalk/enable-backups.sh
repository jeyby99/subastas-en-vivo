#!/usr/bin/env bash
# Turns on the daily database backup of QA or PROD (GPW-92). The account owner runs it once per
# environment in AWS CloudShell (us-east-1), after a version with the backup has been deployed:
#
#   bash enable-backups.sh qa|prod
#
# Changing the property restarts the app: /api answers 502 for about a minute.
set -euo pipefail

case "${1:-}" in
  qa) ENV_NAME=live-auctions-api-qa ;;
  prod) ENV_NAME=live-auctions-prod ;;
  *) echo "Usage: bash enable-backups.sh qa|prod" >&2; exit 2 ;;
esac
export AWS_DEFAULT_REGION=us-east-1 AWS_PAGER=""
bucket=live-auctions-backups-$(aws sts get-caller-identity --query Account --output text)

echo "1/3 Private bucket $bucket: keeps the last 7 days, and old versions for 7 more"
aws s3api head-bucket --bucket "$bucket" > /dev/null 2>&1 || aws s3api create-bucket --bucket "$bucket" > /dev/null
aws s3api put-public-access-block --bucket "$bucket" --public-access-block-configuration \
  BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
# With versions, a server that overwrites a copy cannot destroy it.
aws s3api put-bucket-versioning --bucket "$bucket" --versioning-configuration Status=Enabled
aws s3api put-bucket-lifecycle-configuration --bucket "$bucket" --lifecycle-configuration '{
  "Rules": [{"ID": "keep-7-days", "Status": "Enabled", "Filter": {}, "Expiration": {"Days": 7},
    "NoncurrentVersionExpiration": {"NoncurrentDays": 7}, "AbortIncompleteMultipartUpload": {"DaysAfterInitiation": 1}}]
}' > /dev/null

echo "2/3 The servers may add copies, not read or delete them"
aws iam put-role-policy --role-name aws-elasticbeanstalk-ec2-role --policy-name add-database-backups \
  --policy-document "{\"Version\": \"2012-10-17\", \"Statement\": [{\"Effect\": \"Allow\",
    \"Action\": \"s3:PutObject\", \"Resource\": \"arn:aws:s3:::$bucket/*\"}]}"

echo "3/3 Property BACKUP_TARGET of $ENV_NAME"
aws elasticbeanstalk update-environment --environment-name "$ENV_NAME" --option-settings \
  "Namespace=aws:elasticbeanstalk:application:environment,OptionName=BACKUP_TARGET,Value=s3://$bucket/$1" > /dev/null
aws elasticbeanstalk wait environment-updated --environment-names "$ENV_NAME"
echo "Done. The first copy is made at 03:00 (Ecuador). Check it the next day: bash restore-backup.sh $1"
