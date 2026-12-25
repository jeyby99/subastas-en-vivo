#!/usr/bin/env bash
# Moves the data of QA or PROD from the current environment to the one with two instances (GPW-200), and
# back. The account owner runs it in AWS CloudShell (us-east-1), at a time agreed with the team: the API
# of both environments stops for a few minutes.
#
#   bash move-data.sh qa                       # says what it would do; changes nothing
#   bash move-data.sh qa --apply               # a trial: copies, compares, and checks that the API starts
#   bash move-data.sh qa --apply --replace     # the same, over the data of an earlier trial
#   bash move-data.sh qa --apply --replace --final   # leaves the origin stopped: now move the domain
#   ... --back                                 # from the new environment to the current one
#
# The servers accept no remote commands. While it runs, this script lets the roles of the servers receive
# them (the current environments of QA and PROD share one), without access to the passwords of Parameter
# Store, and removes the permission at the end.
set -euo pipefail
umask 077

usage() { echo "Usage: bash move-data.sh qa|prod [--apply] [--replace] [--final] [--back]" >&2; exit 2; }
case "${1:-}" in
  qa) from=live-auctions-api-qa ;;
  prod) from=live-auctions-prod ;;
  *) usage ;;
esac
TARGET=$1 first=$from to=live-auctions-$1-ha apply='' replace='' final=''
shift
for option in "$@"; do
  case "$option" in
    --apply) apply=1 ;;
    --replace) replace=' --replace' ;;
    --final) final=1 ;;
    --back) swap=$from from=$to to=$swap ;;
    *) usage ;;
  esac
done
export AWS_DEFAULT_REGION=us-east-1 AWS_PAGER=""
ROLES=(aws-elasticbeanstalk-ec2-role "live-auctions-$TARGET-server")
POLICY=move-data-remote-commands
CURRENT=/live-auctions/$TARGET/current-environment # where the good data is, after a final move
API='docker ps -aq --filter label=com.docker.compose.service=api | xargs -r docker'
work=$(mktemp -d)
allowed='' restart=() keep_stopped=()

# Whatever happens, the servers in "restart" get their API back and the permission is removed. With the
# API of both environments running, each one would charge the same auctions: from the moment the data is
# being restored, only the origin starts.
finish() {
  local status=$?
  trap - EXIT
  trap '' HUP INT TERM # a second Ctrl+C must not leave this in the middle
  set +e
  if [ "${#keep_stopped[@]}" -gt 0 ]; then
    run "$API stop" "${keep_stopped[@]}" > /dev/null \
      || echo "WARNING: both APIs may be running and charging the same auctions. Stop the one of $to by hand" >&2
  fi
  if [ "${#restart[@]}" -gt 0 ]; then
    run "$API start" "${restart[@]}" > /dev/null \
      || echo "WARNING: the API did not start. Beanstalk > environment > Actions > Restart app server(s)" >&2
  fi
  for role in $allowed; do
    aws iam delete-role-policy --role-name "$role" --policy-name "$POLICY" \
      || echo "WARNING: remove the policy $POLICY of the role $role by hand" >&2
  done
  rm -rf "$work"
  exit "$status"
}
trap finish EXIT
trap 'exit 130' HUP INT TERM
stop() { echo "$1" >&2; exit 1; }

environment() { # environment <name> <field>
  aws elasticbeanstalk describe-environments --environment-names "$1" --no-include-deleted \
    --query "Environments[0].$2" --output text
}
instances() {
  aws elasticbeanstalk describe-environment-resources --environment-name "$1" \
    --query 'EnvironmentResources.Instances[].Id' --output text
}
# Runs a command on servers, as root, and prints its output. Fails if it fails on one of them.
run() { # run <command> <instance>...
  local command=$1 id instance state try
  shift
  COMMAND=$command python3 -c 'import json, os
print(json.dumps({"commands": ["#!/usr/bin/env bash", "set -euo pipefail", os.environ["COMMAND"]]}))' > "$work/command.json"
  id=$(aws ssm send-command --document-name AWS-RunShellScript --instance-ids "$@" \
    --parameters "file://$work/command.json" --query Command.CommandId --output text) || return 1
  for instance in "$@"; do
    for ((try = 0; try < ${POLL_TRIES:-200}; try++)); do
      # It does not exist for the first moments.
      state=$(aws ssm get-command-invocation --command-id "$id" --instance-id "$instance" \
        --query Status --output text 2> /dev/null || echo Pending)
      case "$state" in Pending | InProgress | Delayed) sleep "${POLL_SECONDS:-3}" ;; *) break ;; esac
    done
    if [ "$state" != Success ]; then
      echo "Server $instance: $state" >&2
      case "$state" in Pending | InProgress | Delayed)
        aws ssm cancel-command --command-id "$id" --instance-ids "$@" || true
        # It must end before the API starts again.
        for ((try = 0; try < ${CANCEL_TRIES:-20}; try++)); do
          state=$(aws ssm get-command-invocation --command-id "$id" --instance-id "$instance" \
            --query Status --output text || echo Pending)
          case "$state" in Pending | InProgress | Delayed | Cancelling) sleep "${CANCEL_SECONDS:-3}" ;; *) break ;; esac
        done ;;
      esac
      aws ssm get-command-invocation --command-id "$id" --instance-id "$instance" \
        --query StandardErrorContent --output text >&2 || true
      return 1
    fi
    aws ssm get-command-invocation --command-id "$id" --instance-id "$instance" \
      --query StandardOutputContent --output text
  done
}

backup() { # backup <instance> <folder>
  run "BACKUP_TARGET=s3://$bucket/$2 /usr/local/bin/backup-database" "$1" \
    | grep -oE "s3://$bucket/$2/[0-9TZ-]+\.dump" | tail -n 1
}
running() { # prints which of these servers have the API running
  local instance container
  for instance in "$@"; do
    container=$(run 'docker ps -q --filter label=com.docker.compose.service=api' "$instance") || return 1
    [ -z "$container" ] || echo "$instance"
  done
}

echo "From $from to $to"
if ! current=$(aws ssm get-parameter --name "$CURRENT" --query Parameter.Value --output text 2> "$work/error"); then
  grep -q ParameterNotFound "$work/error" || stop "$(cat "$work/error")"
  current=$first
fi
[ "$current" = "$from" ] || stop "The good data is in $current: copying $from would replace it with old data.
If that is not true: aws ssm put-parameter --name $CURRENT --type String --overwrite --value $from"
version=$(environment "$from" VersionLabel)
[ "$version" != None ] || stop "The environment $from does not exist"
[ "$version" = "$(environment "$to" VersionLabel)" ] \
  || stop "Both environments must run the same version, so that they have the same tables"
read -ra origin <<< "$(instances "$from")"
read -ra destination <<< "$(instances "$to")"
if [ "${#origin[@]}" = 0 ] || [ "${#destination[@]}" = 0 ]; then stop "Both environments need a running server"; fi
bucket=live-auctions-backups-$(aws sts get-caller-identity --query Account --output text)
aws s3api head-bucket --bucket "$bucket" > /dev/null || stop "Turn on the backups first: bash enable-backups.sh $TARGET"
echo "  version $version, ${#origin[@]} server(s) to ${#destination[@]}"
if [ -z "$apply" ]; then
  echo "Nothing was changed. To move the data: the same command with --apply"
  exit 0
fi

echo "1/5 Permission for the servers to receive commands"
for role in "${ROLES[@]}"; do
  allowed="$allowed $role"
  aws iam put-role-policy --role-name "$role" --policy-name "$POLICY" --policy-document '{
  "Version": "2012-10-17",
  "Statement": [{"Effect": "Allow", "Resource": "*", "Action": ["ssm:UpdateInstanceInformation",
    "ssmmessages:CreateControlChannel", "ssmmessages:CreateDataChannel", "ssmmessages:OpenControlChannel",
    "ssmmessages:OpenDataChannel", "ec2messages:AcknowledgeMessage", "ec2messages:DeleteMessage",
    "ec2messages:FailMessage", "ec2messages:GetEndpoint", "ec2messages:GetMessages", "ec2messages:SendReply"]}]
}'
done
servers=("${origin[@]}" "${destination[@]}")
# A server that could not connect for a long time tries again only once an hour.
for ((try = 0; ; try++)); do
  online=$(aws ssm describe-instance-information \
    --filters "Key=InstanceIds,Values=$(IFS=,; echo "${servers[*]}")" \
    --query "InstanceInformationList[?PingStatus=='Online'].InstanceId" --output text | wc -w)
  [ "$online" -lt "${#servers[@]}" ] || break
  if [ "$try" = "${WAIT_TRIES:-40}" ]; then
    allowed= # keep the permission: without it they never appear
    echo "Only $online of ${#servers[@]} servers answer. Nothing was changed. Try again within an hour." >&2
    echo "If you give up:" >&2
    printf "aws iam delete-role-policy --role-name %s --policy-name $POLICY\n" "${ROLES[@]}" >&2
    exit 1
  fi
  sleep "${WAIT_SECONDS:-15}"
done
run "ls /usr/local/bin/{backup-database,restore-database,count-rows}" "${servers[@]}" > /dev/null
running "${origin[@]}" > "$work/origin-running"
running "${destination[@]}" > "$work/destination-running"

echo "2/5 Stopping the API of both environments"
mapfile -t restart < <(cat "$work/origin-running" "$work/destination-running")
run "$API stop" "${servers[@]}" > /dev/null

echo "3/5 Copying $from"
if [ -n "$replace" ]; then
  # In its own folder: restore-backup.sh takes the newest copy of the other one.
  replaced=$(backup "${destination[0]}" "$TARGET-replaced")
  echo "  what $to had until now: $replaced"
fi
copy=$(backup "${origin[0]}" "$TARGET")
run /usr/local/bin/count-rows "${origin[0]}" > "$work/origin"
echo "  $copy"

echo "4/5 Restoring it in $to"
# The servers cannot read the bucket: this address works for 3 minutes, for this copy only.
address=$(aws s3 presign "$copy" --expires-in 180)
mapfile -t restart < "$work/origin-running"
run "curl -fsS '$address' | /usr/local/bin/restore-database$replace" "${destination[0]}" > "$work/destination"
diff "$work/origin" "$work/destination" || stop "The rows are not the same: do not move the domain"
sed 's/^/  /' "$work/destination"

echo "5/5 Starting the API"
keep_stopped=("${destination[@]}")
run "$API start" "${destination[@]}" > /dev/null
curl -fsS --retry 20 --retry-delay 6 --retry-all-errors "http://$(environment "$to" CNAME)/health/api" \
  | grep -q '"status":"UP"' || stop "The API of $to does not start with this data: look at its logs"
if [ -n "$final" ]; then
  aws ssm put-parameter --name "$CURRENT" --type String --overwrite --value "$to" > /dev/null
  restart=() keep_stopped=()
  echo "Done. $from stays stopped, so nobody writes there. Now move to $to the domain and, in QA, the"
  echo "origins of CloudFront: they also carry the Stripe webhook."
  echo "Do not deploy to $from: that starts its API again, and both would charge the same auctions."
  back=' --back'
  [ "$from" = "$first" ] || back=
  echo "To go back with the new data: bash move-data.sh $TARGET --apply --replace --final$back"
else
  # With both running, each one would close the same auctions and charge them with its own key.
  run "$API stop" "${destination[@]}" > /dev/null
  keep_stopped=()
  echo "Done. $from starts again, and $to stays stopped: both would charge the same auctions."
  echo "To test it for a while: aws elasticbeanstalk restart-app-server --environment-name $to"
  echo "Before moving the domain, repeat it with --apply --replace --final"
fi
