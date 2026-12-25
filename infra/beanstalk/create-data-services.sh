#!/usr/bin/env bash
# Creates the database and the cache that the two instances of QA or PROD share (GPW-200, GPW-199):
# Amazon RDS for PostgreSQL 17 and one ElastiCache for Valkey node. The account owner runs it in AWS
# CloudShell (us-east-1), after the credit check of GPW-199:
#
#   bash create-data-services.sh qa            # shows what is missing and the cost; creates nothing
#   bash create-data-services.sh qa --apply    # creates it (10 to 15 minutes)
#
# Running it again skips what exists. The current environments do not change: nothing uses these
# services until the new load balanced environment is created with them.
#
# The database password is generated here and stored encrypted in Parameter Store. It is never printed.
set -euo pipefail
umask 077

TARGET=${1:-} MODE=${2:-}
case "$TARGET" in qa | prod) ;; *) TARGET= ;; esac
if [ -z "$TARGET" ] || { [ -n "$MODE" ] && [ "$MODE" != --apply ]; }; then
  echo "Usage: bash create-data-services.sh qa|prod [--apply]" >&2
  exit 2
fi
export AWS_DEFAULT_REGION=us-east-1 AWS_PAGER=""

NAME=live-auctions-$TARGET
PASSWORD_PARAMETER=/live-auctions/$TARGET/database-password
TAGS=(Key=project,Value=live-auctions "Key=env,Value=$TARGET")
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# Prints the answer, or nothing when what it asks for does not exist. Any other error stops the script,
# so a missing permission is not read as "it does not exist".
find_one() {
  local answer
  if answer=$("$@" --output text 2> "$work/error"); then
    [ "$answer" = None ] || echo "$answer"
  elif ! grep -qE 'NotFound|NotFoundFault' "$work/error"; then
    cat "$work/error" >&2
    return 1
  fi
}
group_id() {
  find_one aws ec2 describe-security-groups --filters "Name=vpc-id,Values=$vpc" "Name=group-name,Values=$1" \
    --query 'SecurityGroups[0].GroupId'
}
# True if something is missing and must be created now. Without --apply it only says so.
missing() {
  if [ -n "$2" ]; then echo "  exists:  $1"; return 1; fi
  if [ "$MODE" = --apply ]; then echo "  create:  $1"; return 0; fi
  echo "  missing: $1"
  return 1
}

vpc=$(find_one aws ec2 describe-vpcs --filters Name=is-default,Values=true --query 'Vpcs[0].VpcId')
[ -n "$vpc" ] || { echo "This account has no default VPC in us-east-1" >&2; exit 1; }
found=$(aws ec2 describe-subnets --filters "Name=vpc-id,Values=$vpc" Name=default-for-az,Values=true \
  --query 'Subnets[].SubnetId' --output text)
read -ra subnets <<< "$found"
[ "${#subnets[@]}" -ge 2 ] || { echo "The default VPC needs subnets in two zones" >&2; exit 1; }

echo "Security groups: only the instances of $TARGET reach its database and its cache"
app=$(group_id "$NAME-app")
data=$(group_id "$NAME-data")
if missing "$NAME-app, for the instances" "$app"; then
  app=$(aws ec2 create-security-group --vpc-id "$vpc" --group-name "$NAME-app" \
    --description "API instances of $TARGET (GPW-200)" --query GroupId --output text)
  aws ec2 create-tags --resources "$app" --tags "${TAGS[@]}"
fi
if missing "$NAME-data, for the database and the cache" "$data"; then
  data=$(aws ec2 create-security-group --vpc-id "$vpc" --group-name "$NAME-data" \
    --description "Database and cache of $TARGET (GPW-200)" --query GroupId --output text)
  aws ec2 create-tags --resources "$data" --tags "${TAGS[@]}"
fi
for port in 5432 6379; do
  rule=
  if [ -n "$data" ] && [ -n "$app" ]; then
    rule=$(find_one aws ec2 describe-security-groups --group-ids "$data" --query \
      "SecurityGroups[0].IpPermissions[?FromPort==\`$port\`].UserIdGroupPairs[] | [?GroupId=='$app'] | [0].GroupId")
  fi
  if missing "port $port of $NAME-data, only from $NAME-app" "$rule"; then
    aws ec2 authorize-security-group-ingress --group-id "$data" --protocol tcp --port "$port" \
      --source-group "$app" > /dev/null
  fi
done

echo "Database: PostgreSQL 17, db.t4g.micro, 20 GiB, one zone, daily backups for 7 days"
group=$(find_one aws rds describe-db-subnet-groups --db-subnet-group-name "$NAME" \
  --query 'DBSubnetGroups[0].DBSubnetGroupName')
if missing "subnet group $NAME" "$group"; then
  aws rds create-db-subnet-group --db-subnet-group-name "$NAME" --subnet-ids "${subnets[@]}" \
    --db-subnet-group-description "Default subnets (GPW-200)" --tags "${TAGS[@]}" > /dev/null
fi
database=$(find_one aws rds describe-db-instances --db-instance-identifier "$NAME" \
  --query 'DBInstances[0].DBInstanceIdentifier')
password=$(find_one aws ssm get-parameter --name "$PASSWORD_PARAMETER" --query 'Parameter.Name')
if [ -n "$database" ] && [ -z "$password" ]; then
  echo "The database exists without its password in $PASSWORD_PARAMETER. Ask Joel before going on" >&2
  exit 1
fi
# The password goes from openssl to files that only this user reads, never to the command line.
if missing "password in Parameter Store ($PASSWORD_PARAMETER)" "$password"; then
  printf '{"Name": "%s", "Type": "SecureString", "Value": "%s"}' "$PASSWORD_PARAMETER" "$(openssl rand -hex 24)" \
    > "$work/parameter.json"
  aws ssm put-parameter --cli-input-json "file://$work/parameter.json" > /dev/null
fi
if missing "database $NAME" "$database"; then
  printf '{"MasterUserPassword": "%s"}' "$(aws ssm get-parameter --name "$PASSWORD_PARAMETER" --with-decryption \
    --query Parameter.Value --output text)" > "$work/database.json"
  aws rds create-db-instance --cli-input-json "file://$work/database.json" \
    --db-instance-identifier "$NAME" --db-name live_auctions --master-username live_auctions \
    --engine postgres --engine-version 17 --db-instance-class db.t4g.micro \
    --allocated-storage 20 --storage-type gp3 --storage-encrypted --no-multi-az \
    --db-subnet-group-name "$NAME" --vpc-security-group-ids "$data" --no-publicly-accessible \
    --backup-retention-period 7 --copy-tags-to-snapshot --deletion-protection \
    --tags "${TAGS[@]}" > /dev/null
fi

echo "Cache: Valkey, one cache.t4g.micro node, encrypted connections"
group=$(find_one aws elasticache describe-cache-subnet-groups --cache-subnet-group-name "$NAME" \
  --query 'CacheSubnetGroups[0].CacheSubnetGroupName')
if missing "subnet group $NAME" "$group"; then
  aws elasticache create-cache-subnet-group --cache-subnet-group-name "$NAME" --subnet-ids "${subnets[@]}" \
    --cache-subnet-group-description "Default subnets (GPW-200)" --tags "${TAGS[@]}" > /dev/null
fi
cache=$(find_one aws elasticache describe-replication-groups --replication-group-id "$NAME" \
  --query 'ReplicationGroups[0].ReplicationGroupId')
if missing "node $NAME" "$cache"; then
  aws elasticache create-replication-group --replication-group-id "$NAME" \
    --replication-group-description "Events, counters and read cache of $TARGET (GPW-200)" \
    --engine valkey --cache-node-type cache.t4g.micro --num-cache-clusters 1 \
    --no-automatic-failover-enabled --no-multi-az-enabled --transit-encryption-enabled \
    --at-rest-encryption-enabled --cache-subnet-group-name "$NAME" --security-group-ids "$data" \
    --tags "${TAGS[@]}" > /dev/null
fi

if [ "$MODE" != --apply ]; then
  echo "Cost: about USD 0.77 a day (database 0.46, cache 0.31), from the moment they exist."
  echo "Nothing was created. To create what is missing: bash create-data-services.sh $TARGET --apply"
  exit 0
fi

echo "Waiting until both are ready (10 to 15 minutes)..."
aws rds wait db-instance-available --db-instance-identifier "$NAME"
aws elasticache wait replication-group-available --replication-group-id "$NAME"
echo "Values for the new environment (no secrets):"
echo "  Security group of the instances: $app"
echo "  Database: $(aws rds describe-db-instances --db-instance-identifier "$NAME" \
  --query 'DBInstances[0].Endpoint.Address' --output text)"
echo "  Cache:    $(aws elasticache describe-replication-groups --replication-group-id "$NAME" \
  --query 'ReplicationGroups[0].NodeGroups[0].PrimaryEndpoint.Address' --output text)"
