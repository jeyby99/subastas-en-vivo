#!/usr/bin/env bash
# Creates the read replica of QA or PROD, and sends the queries of the auctions to it (GPW-227, GPW-199).
# The account owner runs it in AWS CloudShell (us-east-1), when the environment with two instances already
# serves the domain:
#
#   bash create-read-replica.sh qa            # shows what is missing and the cost; changes nothing
#   bash create-read-replica.sh qa --apply    # creates it (10 to 15 minutes); the servers restart
#   bash create-read-replica.sh qa --off      # the queries read the primary again; the replica stays
#
# Running it again skips what exists. If the replica stops, the API reads the primary on its own.
# scale-down.sh deletes the replica.
set -euo pipefail
umask 077

TARGET=${1:-} MODE=${2:-}
case "$TARGET" in qa | prod) ;; *) TARGET= ;; esac
case "$MODE" in '' | --apply | --off) ;; *) TARGET= ;; esac
[ -n "$TARGET" ] || { echo "Usage: bash create-read-replica.sh qa|prod [--apply|--off]" >&2; exit 2; }
export AWS_DEFAULT_REGION=us-east-1 AWS_PAGER=""

DATA=live-auctions-$TARGET
REPLICA=$DATA-read
NAME=live-auctions-$TARGET-ha
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
stop() { echo "$1" >&2; exit 1; }

# Prints the answer, or nothing when what it asks for does not exist. Any other error stops the script.
find_one() {
  local answer
  if answer=$("$@" --output text 2> "$work/error"); then
    [ "$answer" = None ] || echo "$answer"
  elif ! grep -q NotFound "$work/error"; then
    cat "$work/error" >&2
    return 1
  fi
}
database() { # database <name> <field>
  find_one aws rds describe-db-instances --db-instance-identifier "$1" --query "DBInstances[0].$2"
}
property() {
  find_one aws elasticbeanstalk describe-configuration-settings --application-name live-auctions \
    --environment-name "$NAME" --query \
    "ConfigurationSettings[0].OptionSettings[?OptionName=='APP_READ_DATASOURCE_URL'].Value | [0]"
}
address=$(find_one aws elasticbeanstalk describe-environments --environment-names "$NAME" --no-include-deleted \
  --query 'Environments[0].CNAME')
# move-data.sh leaves the API that is not in use stopped. A change of properties would start it, and two
# running APIs close and charge the same auctions.
running() { curl -fsS -m 15 "http://$address/health/api" 2> /dev/null | grep -q '"status":"UP"'; }
use() { # use <address of the replica, or nothing>
  local namespace=aws:elasticbeanstalk:application:environment change current
  current=$(property) # on its own line, so a question that AWS refuses stops the script
  if [ "$current" != "$1" ]; then
    echo "Changing where $NAME reads: its servers restart"
    change=(--options-to-remove "Namespace=$namespace,OptionName=APP_READ_DATASOURCE_URL")
    if [ -n "$1" ]; then
      printf '[{"Namespace": "%s", "OptionName": "APP_READ_DATASOURCE_URL", "Value": "%s"}]' "$namespace" "$1" \
        > "$work/property.json"
      change=(--option-settings "file://$work/property.json")
    fi
    aws elasticbeanstalk update-environment --environment-name "$NAME" "${change[@]}" > /dev/null
  fi
  for try in 1 2 3; do # each wait gives up after about 7 minutes
    if aws elasticbeanstalk wait environment-updated --environment-names "$NAME"; then break; fi
    [ "$try" -lt 3 ] || stop "$NAME is still updating after 20 minutes. Look at its events, and run this again"
  done
  current=$(property)
  [ "$current" = "$1" ] || stop "$NAME did not take the change. Look at its events, and run this again"
}

if [ "$MODE" = --off ]; then
  [ -n "$address" ] || stop "The environment $NAME does not exist"
  running || stop "The API of $NAME does not answer, so its properties stay as they are"
  use ""
  echo "Done: the queries read the primary. $REPLICA still exists and still costs"
  exit 0
fi

[ "$(database "$DATA" DBInstanceStatus)" = available ] \
  || stop "The database $DATA is not available. Run create-data-services.sh $TARGET --apply first"
echo "Read replica: db.t4g.micro, a copy of $DATA that only reads"
existing=$(database "$REPLICA" DBInstanceIdentifier)
if [ -n "$existing" ]; then
  echo "  exists:  $REPLICA"
elif [ "$MODE" = --apply ]; then
  echo "  create:  $REPLICA"
  group=$(database "$DATA" 'VpcSecurityGroups[0].VpcSecurityGroupId')
  # It takes the encryption, the disk and the subnets of the primary.
  aws rds create-db-instance-read-replica --db-instance-identifier "$REPLICA" --source-db-instance-identifier "$DATA" \
    --db-instance-class db.t4g.micro --no-publicly-accessible --no-multi-az \
    --vpc-security-group-ids "$group" \
    --tags Key=project,Value=live-auctions "Key=env,Value=$TARGET" > /dev/null
else
  echo "  missing: $REPLICA"
fi
if [ "$MODE" != --apply ]; then
  echo "Cost: about USD 0.46 a day, from the moment it exists."
  echo "Nothing was changed. To go on: bash create-read-replica.sh $TARGET --apply"
  exit 0
fi

echo "Waiting until it is ready (10 to 15 minutes)..."
aws rds wait db-instance-available --db-instance-identifier "$REPLICA"
if [ -z "$address" ] || ! running; then
  stop "The replica is ready, but the API of $NAME is not running, so nothing else changed.
Run this again when $NAME serves the domain"
fi
host=$(database "$REPLICA" Endpoint.Address)
use "jdbc:postgresql://$host:5432/live_auctions?sslmode=require"

# A search with text is never in the cache. After --close, /api answers only through the gateway.
for ((try = 0; try < ${WAIT_TRIES:-20}; try++)); do
  answer=$(curl -sS -m 15 -D - -o /dev/null "http://$address/api/auctions?q=replica-check" | tr -d '\r') || true
  if grep -qiE '^x-read-source: *replica$' <<< "$answer"; then
    echo "Ready: the queries read $REPLICA"
    exit 0
  fi
  if grep -qE '^HTTP/[0-9.]+ 403' <<< "$answer"; then
    echo "Ready, but /api is closed here. Look for \"X-Read-Source: replica\" in the answer of the gateway to /api/auctions?q=x"
    exit 0
  fi
  sleep "${WAIT_SECONDS:-6}"
done
stop "The API still reads the primary: it does not reach $REPLICA. Look at its log. Bids and queries keep working"
