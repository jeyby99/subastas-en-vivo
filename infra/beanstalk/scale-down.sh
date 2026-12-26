#!/usr/bin/env bash
# After the grading: deletes what makes the environment with two instances cost money (GPW-200, point 11 of
# GPW-199). QA or PROD keeps working in its environment with one server. The account owner runs it in AWS
# CloudShell (us-east-1):
#
#   bash scale-down.sh qa            # checks that nobody uses it and shows what it would delete
#   bash scale-down.sh qa --apply    # deletes it; it cannot be undone (20 to 30 minutes)
#
# Before it, move-data.sh brings the data back (--apply --replace --final --back) and the domain points to
# the environment with one server. This script stops if that is not true. It keeps a last copy of the
# database, and what is free: certificate, roles, security groups and the secrets of Parameter Store.
set -euo pipefail

TARGET=${1:-} MODE=${2:-}
case "$TARGET" in
  qa) CURRENT=live-auctions-api-qa SITES=(grupo2qa.programacionwebuce.net d3c4b42o70et93.cloudfront.net) ;;
  prod) CURRENT=live-auctions-prod SITES=(grupo2prod.programacionwebuce.net) ;;
  *) TARGET= ;;
esac
if [ -z "$TARGET" ] || { [ -n "$MODE" ] && [ "$MODE" != --apply ]; }; then
  echo "Usage: bash scale-down.sh qa|prod [--apply]" >&2
  exit 2
fi
export AWS_DEFAULT_REGION=us-east-1 AWS_PAGER=""
NAME=live-auctions-$TARGET-ha
DATA=live-auctions-$TARGET
error=$(mktemp)
trap 'rm -f "$error"' EXIT
stop() { echo "$1" >&2; exit 1; }

# Prints the answer, or nothing when what it asks for does not exist. Any other error stops the script.
find_one() {
  local answer
  if answer=$("$@" --output text 2> "$error"); then
    [ "$answer" = None ] || echo "$answer"
  elif ! grep -q NotFound "$error"; then
    cat "$error" >&2
    return 1
  fi
}
environment() { # environment <name> <field>
  find_one aws elasticbeanstalk describe-environments --environment-names "$1" --no-include-deleted \
    --query "Environments[0].$2"
}
look() { # what is left
  status=$(environment "$NAME" Status)
  api=$(find_one aws apigatewayv2 get-apis --query "Items[?Name=='$NAME'] | [0].ApiId")
  link=$(find_one aws apigatewayv2 get-vpc-links --query "Items[?Name=='$NAME'] | [0].VpcLinkId")
  database=$(find_one aws rds describe-db-instances --db-instance-identifier "$DATA" \
    --query 'DBInstances[0].DBInstanceStatus')
  replica=$(find_one aws rds describe-db-instances --db-instance-identifier "$DATA" \
    --query 'DBInstances[0].ReadReplicaDBInstanceIdentifiers[0]')
  cache=$(find_one aws elasticache describe-replication-groups --replication-group-id "$DATA" \
    --query 'ReplicationGroups[0].Status')
}
left() { # left <text>: a line for each thing that exists
  [ -z "$status" ] || echo "$1 environment $NAME, with its load balancer and its servers"
  [ -z "$api" ] || echo "$1 API Gateway $NAME"
  [ -z "$link" ] || echo "$1 private connection of the gateway"
  [ -z "$replica" ] || echo "$1 read replica $replica"
  [ -z "$database" ] || echo "$1 database $DATA"
  [ -z "$cache" ] || echo "$1 cache $DATA"
}
answers() { curl -fsS -m 15 --retry 2 -o /dev/null "$1"; }

look
echo "Nobody may use $NAME"
marker=$(find_one aws ssm get-parameter --name "/live-auctions/$TARGET/current-environment" --query Parameter.Value)
[ "${marker:-$CURRENT}" = "$CURRENT" ] \
  || stop "  The good data is in $marker. First: bash move-data.sh $TARGET --apply --replace --final --back"
# Nginx answers 502 when the API is stopped. Any other answer, or none, does not prove that it is. It asks
# several times because the load balancer may send each question to another server.
if [ -n "$status" ] && [ "$status" != Terminating ]; then
  address=$(environment "$NAME" CNAME)
  for try in 1 2 3 4; do
    code=$(curl -sS -m 15 -o /dev/null -w '%{http_code}' "http://$address/health/api") || true
    [ "$code" = 502 ] || stop "  The API of $NAME may be running: http://$address/health/api answers $code, not 502.
  move-data.sh leaves it stopped when it brings the data back"
  done
fi
answers "http://$(environment "$CURRENT" EndpointURL)/api/auctions" || stop "  $CURRENT does not answer"
# The API of $NAME is stopped, so an address that answers does not go there.
for site in "${SITES[@]}"; do
  answers "https://$site/api/auctions" || stop "  https://$site does not reach the API of $CURRENT: move it first"
done
if [ -n "$api" ]; then
  page=$(curl -fsS -m 15 --retry 2 "https://${SITES[0]}")
  [[ "$page" != *"$api.execute-api"* ]] \
    || stop "  The web still calls the gateway: remove its address from the variables of GitHub and deploy again"
fi
echo "  ok: $CURRENT serves ${SITES[*]}"

if [ "$MODE" != --apply ]; then
  left "Would delete:"
  echo "Nothing was deleted. The apps must not call the gateway either: check them by hand."
  echo "To go on: bash scale-down.sh $TARGET --apply"
  exit 0
fi

if [ -n "$api" ]; then
  echo "Deleting the API Gateway"
  aws apigatewayv2 delete-api --api-id "$api"
fi
if [ -n "$link" ]; then
  echo "Deleting its private connection"
  aws apigatewayv2 delete-vpc-link --vpc-link-id "$link" > /dev/null
  for ((try = 0; try < 40; try++)); do # before the load balancer that it uses
    link=$(find_one aws apigatewayv2 get-vpc-links --query "Items[?Name=='$NAME'] | [0].VpcLinkId")
    [ -n "$link" ] || break
    sleep "${LINK_SECONDS:-15}"
  done
fi
if [ -n "$status" ]; then
  echo "Terminating $NAME"
  [ "$status" = Terminating ] || aws elasticbeanstalk terminate-environment --environment-name "$NAME" > /dev/null
  for try in 1 2 3; do # each wait gives up after about 7 minutes
    if aws elasticbeanstalk wait environment-terminated --environment-names "$NAME"; then break; fi
  done
fi
delete_database() { # delete_database <name> <option of the last copy>...
  aws rds modify-db-instance --db-instance-identifier "$1" --no-deletion-protection --apply-immediately > /dev/null
  aws rds delete-db-instance --db-instance-identifier "$@" > /dev/null
}
if [ -n "$replica" ]; then
  # First: without its primary, AWS turns it into a database of its own, which goes on costing.
  echo "Deleting the read replica"
  delete_database "$replica" --skip-final-snapshot
  aws rds wait db-instance-deleted --db-instance-identifier "$replica"
fi
if [ -n "$database" ] && [ "$database" != deleting ]; then
  snapshot=$DATA-final-$(date +%Y%m%d-%H%M)
  echo "Deleting the database, with a last copy: $snapshot"
  delete_database "$DATA" --final-db-snapshot-identifier "$snapshot"
fi
if [ -n "$cache" ] && [ "$cache" != deleting ]; then
  echo "Deleting the cache"
  aws elasticache delete-replication-group --replication-group-id "$DATA" > /dev/null
fi
[ -z "$database" ] || aws rds wait db-instance-deleted --db-instance-identifier "$DATA"
[ -z "$cache" ] || aws elasticache wait replication-group-deleted --replication-group-id "$DATA"

look
if [ -n "$status$api$link$replica$database$cache" ]; then
  left "still there:" >&2
  stop "Look at it in the console and run this again"
fi
echo "Done: only $CURRENT is left, about USD 0.65 a day. In GitHub, delete the variables of the environment with"
echo "two instances. The last copy of the database costs a few cents a month. When the data has been checked:"
echo "aws rds delete-db-snapshot --db-snapshot-identifier ${snapshot:-$DATA-final-...}"
