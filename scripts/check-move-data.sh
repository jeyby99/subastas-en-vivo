#!/usr/bin/env bash
# Runs infra/beanstalk/move-data.sh (GPW-200) against a pretend AWS that remembers which API is stopped
# and whether the servers have the permission. It needs no account and changes nothing:
#
#   bash scripts/check-move-data.sh
#
# check-database-copy.sh tests the commands of the servers with real databases.
set -euo pipefail

script=$(cd "$(dirname "$0")/.." && pwd)/infra/beanstalk/move-data.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "::error::$1"; cat "$work/output" 2> /dev/null || true; exit 1; }

mkdir -p "$work/bin"
cat > "$work/bin/curl" <<'STUB'
#!/usr/bin/env bash
if [ -e "$PRETEND_AWS/down" ]; then echo '{"status":"DOWN"}'; else echo '{"status":"UP"}'; fi
STUB
cat > "$work/bin/aws" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
state=$PRETEND_AWS
echo "$*" >> "$state/calls"
value() { # value <option> <arguments>
  local option=$1
  shift
  while [ "$1" != "$option" ]; do shift; done
  echo "$2"
}
case "$1 $2" in
  "elasticbeanstalk describe-environments")
    case "$*" in
      *-ha*.VersionLabel*) cat "$state/new-version" ;;
      *.VersionLabel*) echo v7 ;;
      *.CNAME*) echo new.example.test ;;
    esac ;;
  "elasticbeanstalk describe-environment-resources")
    case "$*" in *-ha*) printf 'i-new1\ti-new2\n' ;; *) echo i-old ;; esac ;;
  "sts get-caller-identity") echo 123 ;;
  "s3api head-bucket") ;;
  "s3 presign") echo "https://signed.example.test/copy?a=1&signature=hidden" ;;
  "iam put-role-policy") value --policy-document "$@" > "$state/permission-$(value --role-name "$@")" ;;
  "iam delete-role-policy") rm "$state/permission-$(value --role-name "$@")" ;;
  "ssm get-parameter")
    if [ -e "$state/current" ]; then cat "$state/current"; else echo "(ParameterNotFound)" >&2; exit 254; fi ;;
  "ssm put-parameter") value --value "$@" > "$state/current" ;;
  "ssm describe-instance-information")
    if [ -e "$state/offline" ]; then echo i-old; else printf 'i-old\ti-new1\ti-new2\n'; fi ;;
  "ssm send-command")
    # The servers of each environment have their own role.
    for role in aws-elasticbeanstalk-ec2-role live-auctions-qa-server; do
      [ -e "$state/permission-$role" ] || { echo "No permission" >&2; exit 254; }
    done
    file=$(value --parameters "$@")
    command=$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["commands"][-1])' "${file#file://}")
    servers=$(sed -E 's/.*--instance-ids (.*) --parameters.*/\1/' <<< "$*")
    echo "$servers: $command" >> "$state/commands"
    echo "$command" > "$state/last"
    if [ -e "$state/interrupt" ] && [[ "$command" == *"docker st"* ]]; then kill -TERM "$(cat "$state/interrupt")"; fi
    if [ -e "$state/stop-refused" ] && [[ "$servers $command" == i-new*"docker stop" ]]; then echo "Refused" >&2; exit 254; fi
    case "$command" in
      *"docker stop") for server in $servers; do touch "$state/stopped-$server"; done ;;
      *"docker start") for server in $servers; do rm -f "$state/stopped-$server"; done ;;
    esac
    echo command-1 ;;
  "ssm get-command-invocation")
    command=$(cat "$state/last")
    result=Success output=
    case "$command" in
      "docker ps -q"*)
        [ -e "$state/stopped-$(value --instance-id "$@")" ] || output=container-1
        [ ! -e "$state/question-fails" ] || result=Failed ;;
      *backup-database)
        folder=${command#*BACKUP_TARGET=}
        output="Backup ${folder%% *}/2026-01-01T00-00-00Z.dump: 9 bytes" ;;
      *count-rows) output=$'bids 4\nusers 25' ;;
      curl*restore-database*)
        output=$(cat "$state/restored")
        [ ! -e "$state/restore-result" ] || result=$(cat "$state/restore-result") ;;
    esac
    if [ "$result" = Cancelling ] && [[ "$*" == *Status* ]]; then
      echo Cancelled > "$state/restore-result" # the next answer
    elif [ "$result" = Cancelled ]; then echo "cancelled" >> "$state/commands"; fi
    case "$*" in *Status*) echo "$result" ;; *StandardOutput*) echo "$output" ;; *) echo "the reason" ;; esac ;;
  "ssm cancel-command") echo "cancel" >> "$state/commands"; echo Cancelling > "$state/restore-result" ;;
  *) echo "Unexpected: aws $*" >&2; exit 1 ;;
esac
STUB
chmod +x "$work/bin/aws" "$work/bin/curl"
export PATH="$work/bin:$PATH" PRETEND_AWS=$work/aws POLL_SECONDS=0 WAIT_SECONDS=0 WAIT_TRIES=2 POLL_TRIES=2 CANCEL_SECONDS=0 CANCEL_TRIES=3

# Each case starts with a new pretend AWS.
new_case() {
  rm -rf "$PRETEND_AWS"
  mkdir "$PRETEND_AWS"
  touch "$PRETEND_AWS/commands"
  echo v7 > "$PRETEND_AWS/new-version"
  printf 'bids 4\nusers 25\n' > "$PRETEND_AWS/restored"
}
move() { bash "$script" "$@" > "$work/output" 2>&1; }
stopped() { (cd "$PRETEND_AWS" && find . -name 'stopped-*' | sort | tr -d '\n'); }
ends_as() { # ends_as <case> <servers with the API stopped>
  [ "$(stopped)" = "$2" ] || fail "$1: wrong servers with the API stopped: $(stopped)"
  [ -z "$(find "$PRETEND_AWS" -name 'permission-*')" ] || fail "$1: the permission must be removed"
}

new_case
for wrong in "" "test" "qa --aply"; do
  # shellcheck disable=SC2086
  if move $wrong; then fail "It must reject: $wrong"; fi
done
move qa || fail "The preview failed"
if grep -qE '^(iam|ssm (send|put))' "$PRETEND_AWS/calls"; then fail "Without --apply nothing may change"; fi
echo v8 > "$PRETEND_AWS/new-version"
if move qa --apply; then fail "Different versions must stop it"; fi
[ ! -s "$PRETEND_AWS/commands" ] || fail "Different versions must stop it before any command"
echo "Changes nothing without --apply or with different versions: ok"

new_case
move qa --apply || fail "The move failed"
ends_as "Trial" "./stopped-i-new1./stopped-i-new2"
sed -E 's/docker ps .*docker (stop|start)$/\1/; s/: ls .*/: ls/; s/docker ps -q .*api$/running?/; s|/usr/local/bin/||' \
  "$PRETEND_AWS/commands" > "$work/steps"
diff "$work/steps" - <<'STEPS' || fail "The steps are not the expected ones"
i-old i-new1 i-new2: ls
i-old: running?
i-new1: running?
i-new2: running?
i-old i-new1 i-new2: stop
i-old: BACKUP_TARGET=s3://live-auctions-backups-123/qa backup-database
i-old: count-rows
i-new1: curl -fsS 'https://signed.example.test/copy?a=1&signature=hidden' | restore-database
i-new1 i-new2: start
i-new1 i-new2: stop
i-old: start
STEPS
if grep -q "signature" "$work/output"; then fail "The address of the copy must not be printed"; fi
echo "Copies with every API stopped, and only the origin starts again: ok"

new_case
move qa --apply --replace --final || fail "The final move failed"
ends_as "Final" "./stopped-i-old"
grep -q "restore-database --replace" "$PRETEND_AWS/commands" || fail "--replace must reach the server"
[ "$(grep -n "^i-new1: BACKUP_TARGET=s3://live-auctions-backups-123/qa-replaced " "$PRETEND_AWS/commands" | cut -d: -f1)" -lt \
  "$(grep -n "^i-new1: curl" "$PRETEND_AWS/commands" | cut -d: -f1)" ] || fail "--replace must copy the old data first"
rm "$PRETEND_AWS/stopped-i-old" # a deployment starts the old API again
if move qa --apply --replace --final; then fail "A finished move must not be repeated: it would bring the old data"; fi
ends_as "Repeated move" ""
[ "$(grep -c curl "$PRETEND_AWS/commands")" = 1 ] || fail "A repeated move must restore nothing"
move qa --apply --replace --final --back || fail "Going back failed"
ends_as "Going back" "./stopped-i-new1./stopped-i-new2"
grep -q "^i-old: curl" "$PRETEND_AWS/commands" || fail "Going back must restore in the current environment"
new_case
if move qa --apply --replace --final --back; then fail "Before a final move the new environment has only old copies"; fi
[ ! -s "$PRETEND_AWS/commands" ] || fail "A move from the wrong environment must stop before any command"
echo "The final move leaves only the origin stopped, also going back: ok"

both_new=./stopped-i-new1./stopped-i-new2
for result in Failed InProgress; do
  new_case
  echo "$result" > "$PRETEND_AWS/restore-result"
  if move qa --apply --final; then fail "A restore that ends as $result must stop it"; fi
  grep -q "^i-new1: curl" "$PRETEND_AWS/commands" || fail "The case $result must reach the restore"
  ends_as "Restore $result" "$both_new"
  [ ! -e "$PRETEND_AWS/current" ] || fail "Restore $result: the move is not finished"
done
sed -n '/^cancel$/,$p' "$PRETEND_AWS/commands" | sed 's/docker ps .*docker //' | xargs | grep -q "^cancel cancelled .*i-old: start$" \
  || fail "A slow restore ends before the API starts"
new_case
printf 'bids 3\nusers 25\n' > "$PRETEND_AWS/restored"
if move qa --apply --final; then fail "Different rows must stop it"; fi
ends_as "Different rows" "$both_new"
new_case
touch "$PRETEND_AWS/down"
if move qa --apply --final; then fail "An API that does not start must stop it"; fi
ends_as "API down" "$both_new"
new_case
touch "$PRETEND_AWS/stop-refused"
if move qa --apply; then fail "If the new API cannot be stopped it must fail"; fi
ends_as "Stop refused" ""
grep -q "WARNING: both APIs may be running" "$work/output" || fail "It must say that both APIs are running"
echo "After a failure only the current environment works: ok"

new_case
touch "$PRETEND_AWS/question-fails"
if move qa --apply; then fail "If a server does not answer it must stop"; fi
ends_as "No answer" ""
if grep -q "docker stop" "$PRETEND_AWS/commands"; then fail "If a server does not answer nothing may stop"; fi
new_case
touch "$PRETEND_AWS/stopped-i-new1" "$PRETEND_AWS/stopped-i-new2" # after a trial
status=0
bash -c 'echo $$ > "$PRETEND_AWS/interrupt"; exec bash "$0" qa --apply' "$script" > "$work/output" 2>&1 || status=$?
[ "$status" = 130 ] || fail "The interruption must stop it, not $status"
ends_as "Interrupted twice" "$both_new"
echo "Leaves the servers as they were if nothing was copied: ok"

new_case
touch "$PRETEND_AWS/offline"
if move qa --apply; then fail "Without all the servers it must stop"; fi
[ ! -s "$PRETEND_AWS/commands" ] || fail "Without all the servers it must not send commands"
if grep -qE 'GetParameter|:\*' "$PRETEND_AWS"/permission-*; then fail "The permission must not read passwords"; fi
[ "$(grep -c "delete-role-policy" "$work/output")" = 2 ] || fail "It must say how to remove the permission"
echo "Waits for the servers, with a small permission: ok"
