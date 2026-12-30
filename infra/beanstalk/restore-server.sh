#!/usr/bin/env bash
# Puts a backup of S3 in the server of QA or PROD (GPW-92), for example after the old server was lost. The
# account owner runs it in AWS CloudShell (us-east-1), with restore-backup.sh in the same folder:
#
#   bash restore-server.sh qa                 # the newest copy that has users
#   bash restore-server.sh qa <copy>.dump     # this copy
#   ... --replace                             # also if the database has data: it is copied to S3 and deleted
#
# It tests the copy and asks for the name of the environment before it changes anything. Then the API stops
# for a few minutes. The server accepts no remote commands: this script lets it receive them and always
# removes that permission at the end. The servers of QA and PROD share the role, so both have it meanwhile.
set -euo pipefail
umask 077

usage() { echo "Usage: bash restore-server.sh qa|prod [<copy>.dump] [--replace]" >&2; exit 2; }
case "${1:-}" in
  qa) ENV_NAME=live-auctions-api-qa ;;
  prod) ENV_NAME=live-auctions-prod ;;
  *) usage ;;
esac
TARGET=$1 copy='' replace=''
shift
for option in "$@"; do
  if [ "$option" = --replace ]; then replace=' --replace'
  elif [ -z "$copy" ] && [[ "$option" =~ ^[0-9TZ-]+\.dump$ ]]; then copy=$option
  else usage; fi
done
export AWS_DEFAULT_REGION=us-east-1 AWS_PAGER=""
ROLE=aws-elasticbeanstalk-ec2-role
POLICY=restore-server-remote-commands
API='docker ps -aq --filter label=com.docker.compose.service=api | xargs -r docker'
check=$(dirname "$0")/restore-backup.sh
work=$(mktemp -d)
allowed='' stopped='' pending=''
stop() { echo "$1" >&2; exit 1; }

# Whatever happens: no restore keeps running, the API starts again and the permission is removed. A restore
# is one transaction, so one that did not finish leaves the database as it was.
finish() {
  local status=$?
  trap - EXIT
  trap '' HUP INT TERM # a second Ctrl+C must not leave this in the middle
  set +e
  [ -z "$pending" ] || cancel
  if [ -n "$stopped" ]; then
    run "$API start" > /dev/null \
      || echo "WARNING: the API did not start. Beanstalk > environment > Actions > Restart app server(s)" >&2
  fi
  if [ -n "$allowed" ]; then
    aws iam delete-role-policy --role-name $ROLE --policy-name $POLICY \
      || echo "WARNING: remove it by hand: aws iam delete-role-policy --role-name $ROLE --policy-name $POLICY" >&2
  fi
  rm -rf "$work"
  exit "$status"
}
trap finish EXIT
trap 'exit 130' HUP INT TERM

environment() { # environment <field>
  aws elasticbeanstalk describe-environments --environment-names "$ENV_NAME" --no-include-deleted \
    --query "Environments[0].$1" --output text
}
answer() { # answer <field>: of the command that was sent last
  aws ssm get-command-invocation --command-id "$pending" --instance-id "$server" --query "$1" --output text
}
wait_end() { # waits until that command ends and leaves its result in "state"
  local try
  for ((try = 0; try < ${POLL_TRIES:-200}; try++)); do
    state=$(answer Status 2> /dev/null || echo Pending) # it does not exist for the first moments
    case "$state" in Pending | InProgress | Delayed | Cancelling) sleep "${POLL_SECONDS:-3}" ;; *) return 0 ;; esac
  done
}
cancel() {
  aws ssm cancel-command --command-id "$pending" --instance-ids "$server"
  wait_end
  pending=
}
# Runs a command on the server, as root, and prints its output. Fails if it fails. As in move-data.sh, which
# does it on several servers: each script is downloaded alone, so they do not share a file.
run() { # run <command>
  local state
  COMMAND=$1 python3 -c 'import json, os
print(json.dumps({"commands": ["#!/usr/bin/env bash", "set -euo pipefail", os.environ["COMMAND"]]}))' > "$work/command.json"
  pending=$(aws ssm send-command --document-name AWS-RunShellScript --instance-ids "$server" \
    --parameters "file://$work/command.json" --query Command.CommandId --output text) || return 1
  wait_end
  if [ "$state" != Success ]; then
    echo "Server $server: $state" >&2
    answer StandardErrorContent | sed -E 's|https://[^ ]*|(address)|g' >&2 || true
    case "$state" in Pending | InProgress | Delayed | Cancelling) cancel ;; esac
    pending=
    return 1
  fi
  answer StandardOutputContent
  pending=
}
online() { # waits until the server can receive commands
  local try
  for ((try = 0; try < $1; try++)); do
    [ -z "$(aws ssm describe-instance-information --filters "Key=InstanceIds,Values=$server" \
      --query "InstanceInformationList[?PingStatus=='Online'].InstanceId" --output text)" ] || return 0
    sleep "${WAIT_SECONDS:-15}"
  done
  return 1
}

[ -f "$check" ] || stop "Download restore-backup.sh to the same folder first"
version=$(environment VersionLabel)
[ "$version" != None ] || stop "The environment $ENV_NAME does not exist: bash create-environment.sh $TARGET"
# After a move to the environment with two instances, this API would charge the same auctions (GPW-200).
if ! current=$(aws ssm get-parameter --name "/live-auctions/$TARGET/current-environment" \
  --query Parameter.Value --output text 2> "$work/error"); then
  grep -q ParameterNotFound "$work/error" || stop "$(cat "$work/error")"
  current=$ENV_NAME
fi
[ "$current" = "$ENV_NAME" ] || stop "The data of $TARGET is in $current, not in $ENV_NAME"
server=$(aws elasticbeanstalk describe-environment-resources --environment-name "$ENV_NAME" \
  --query 'EnvironmentResources.Instances[].Id' --output text)
[[ "$server" =~ ^i-[a-z0-9]+$ ]] || stop "$ENV_NAME must have one running server. It has: ${server:-none}"
bucket=live-auctions-backups-$(aws sts get-caller-identity --query Account --output text)

echo "1/4 Testing the copy in a temporary database"
copies=$copy
[ -n "$copy" ] || copies=$(aws s3 ls "s3://$bucket/$TARGET/" | awk '{print $4}' | grep '\.dump$' | sort -r || true)
copy=
for candidate in $copies; do
  # A new server with an empty database also makes a copy, and it is the newest one.
  if bash "$check" "$TARGET" "$candidate" > "$work/tested" && ! grep -qx "users: 0 rows" "$work/tested"; then
    copy=$candidate
    break
  fi
  echo "  $candidate has no users or cannot be restored"
done
[ -n "$copy" ] || stop "There is no copy with data. Nothing was changed"
sed 's/^/  /' "$work/tested"
echo "This copy goes to $ENV_NAME, version $version, server $server."
echo "Its API stops for a few minutes, and the server may restart once."
[ -z "$replace" ] || echo "--replace: what its database has now is DELETED, after a copy to s3://$bucket/$TARGET-replaced"
read -r -p "To continue, type the name of the environment: " typed || true
[ "$typed" = "$ENV_NAME" ] || stop "It is not $ENV_NAME. Nothing was changed"

echo "2/4 Permission for the server to receive commands"
allowed=1
aws iam put-role-policy --role-name $ROLE --policy-name $POLICY --policy-document '{
  "Version": "2012-10-17",
  "Statement": [{"Effect": "Allow", "Resource": "*", "Action": ["ssm:UpdateInstanceInformation",
    "ssmmessages:CreateControlChannel", "ssmmessages:CreateDataChannel", "ssmmessages:OpenControlChannel",
    "ssmmessages:OpenDataChannel", "ec2messages:AcknowledgeMessage", "ec2messages:DeleteMessage",
    "ec2messages:FailMessage", "ec2messages:GetEndpoint", "ec2messages:GetMessages", "ec2messages:SendReply"]}]
}'
# A server that started without the permission tries again only once an hour, or when it starts.
if ! online "${WAIT_TRIES:-8}"; then
  echo "  The server does not answer yet: restarting it"
  aws ec2 reboot-instances --instance-ids "$server"
  online "${WAIT_TRIES:-40}" || stop "The server does not answer. The database did not change. Try again"
fi
run /usr/local/bin/count-rows > "$work/before" || stop "Deploy a version that has restore-database first"
if [ -z "$replace" ] && grep -v '^flyway_schema_history ' "$work/before" | grep -v ' 0$'; then
  stop "The database already has the rows above. Nothing was changed. To delete them: --replace"
fi

echo "3/4 Stopping the API and restoring"
stopped=1
run "$API stop" > /dev/null
[ -z "$replace" ] || run "BACKUP_TARGET=s3://$bucket/$TARGET-replaced /usr/local/bin/backup-database"
# The server cannot read the bucket: this address works for 3 minutes, for this copy only. Never print it.
address=$(aws s3 presign "s3://$bucket/$TARGET/$copy" --expires-in 180)
run "curl -fsS '$address' | /usr/local/bin/restore-database$replace" > "$work/restored"
sed -n 's/^\([a-z_]*\): \([0-9]*\) rows$/\1 \2/p' "$work/tested" | sort > "$work/expected"
grep -Fxf "$work/expected" "$work/restored" | sort | diff "$work/expected" - \
  || stop "The rows are not the ones of the copy (above). The API starts with this data: check it"
sed 's/^/  /' "$work/restored"

echo "4/4 Starting the API"
run "$API start" > /dev/null
stopped=
curl -fsS --retry 20 --retry-delay 6 --retry-all-errors "http://$(environment CNAME)/health/api" \
  | grep -q '"status":"UP"' || stop "The data is restored, but the API does not start: look at its logs"
echo "Done: $copy is in $ENV_NAME. Now turn the backups on again: bash enable-backups.sh $TARGET"
