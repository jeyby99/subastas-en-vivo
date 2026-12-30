#!/usr/bin/env bash
# Runs infra/beanstalk/restore-server.sh (GPW-92), with the real restore-backup.sh, against a pretend AWS
# and a pretend Docker. They remember if the API is stopped and if the server has the permission:
#
#   bash scripts/check-restore-server.sh
#
# check-database-backup.sh and check-database-copy.sh test the copies with real databases.
set -euo pipefail

script=$(cd "$(dirname "$0")/.." && pwd)/infra/beanstalk/restore-server.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "::error::$1"; cat "$work/output" 2> /dev/null || true; exit 1; }

mkdir -p "$work/bin"
cat > "$work/bin/curl" <<'STUB'
#!/usr/bin/env bash
if [ -e "$PRETEND_AWS/down" ]; then echo '{"status":"DOWN"}'; else echo '{"status":"UP"}'; fi
STUB
# The temporary PostgreSQL of restore-backup.sh: its rows are the ones of the copy downloaded last.
cat > "$work/bin/docker" <<'STUB'
#!/usr/bin/env bash
case "$*" in
  *"FROM users") cat "$PRETEND_AWS/copies/$(cat "$PRETEND_AWS/downloaded")" ;;
  *"FROM "*) echo 4 ;;
esac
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
    case "$*" in *.VersionLabel*) cat "$state/version" ;; *.CNAME*) echo qa.example.test ;; esac ;;
  "elasticbeanstalk describe-environment-resources") echo i-new ;;
  "sts get-caller-identity") echo 123 ;;
  "s3 ls") for copy in $(ls "$state/copies"); do echo "2026-01-01 08:00:00 9 $copy"; done ;;
  "s3 cp") basename "$4" > "$state/downloaded"; touch "$5" ;;
  "s3 presign") echo "https://signed.example.test/copy?a=1&signature=hidden" ;;
  "iam put-role-policy") value --policy-document "$@" > "$state/permission" ;;
  "iam delete-role-policy") rm "$state/permission" ;;
  "ssm get-parameter")
    if [ -e "$state/current" ]; then cat "$state/current"; else echo "(ParameterNotFound)" >&2; exit 254; fi ;;
  "ssm describe-instance-information") [ -e "$state/offline" ] || echo i-new ;;
  "ec2 reboot-instances") echo reboot >> "$state/commands"; [ -e "$state/broken" ] || rm -f "$state/offline" ;;
  "ssm send-command")
    [ -e "$state/permission" ] || { echo "No permission" >&2; exit 254; }
    file=$(value --parameters "$@")
    command=$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["commands"][-1])' "${file#file://}")
    echo "$command" >> "$state/commands"
    echo "$command" > "$state/last"
    case "$command" in
      *"docker stop") touch "$state/stopped" ;;
      *"docker start") rm -f "$state/stopped" ;;
    esac
    echo command-1 ;;
  "ssm get-command-invocation")
    result=Success output=
    case "$(cat "$state/last")" in
      *count-rows) output=$(cat "$state/rows") ;;
      curl*)
        output=$(cat "$state/restored")
        if [ -e "$state/interrupt" ]; then kill -TERM "$(cat "$state/interrupt")"; rm "$state/interrupt"; fi
        [ ! -e "$state/restore-result" ] || result=$(cat "$state/restore-result") ;;
    esac
    case "$*" in *Status*) echo "$result" ;; *StandardOutput*) echo "$output" ;;
      *) echo "the reason: 'https://signed.example.test/copy?a=1&signature=hidden' failed" ;; esac ;;
  "ssm cancel-command") echo cancel >> "$state/commands"; echo Cancelled > "$state/restore-result" ;;
  *) echo "Unexpected: aws $*" >&2; exit 1 ;;
esac
STUB
chmod +x "$work"/bin/*
export PATH="$work/bin:$PATH" PRETEND_AWS=$work/aws POLL_SECONDS=0 WAIT_SECONDS=0 WAIT_TRIES=2 POLL_TRIES=2

newest=2026-01-03T08-00-00Z.dump good=2026-01-02T08-00-00Z.dump old=2026-01-01T08-00-00Z.dump
# Each case starts with a new server, empty, and three copies. The newest one was made after the loss.
new_case() {
  rm -rf "$PRETEND_AWS"
  mkdir -p "$PRETEND_AWS/copies"
  touch "$PRETEND_AWS/commands"
  echo v7 > "$PRETEND_AWS/version"
  echo 0 > "$PRETEND_AWS/copies/$newest"
  echo 25 > "$PRETEND_AWS/copies/$good"
  echo 25 > "$PRETEND_AWS/copies/$old"
  printf 'auctions 0\nflyway_schema_history 4\nusers 0\n' > "$PRETEND_AWS/rows"
  printf 'auctions 4\nbids 4\nflyway_schema_history 4\nitems 4\npayment_attempts 4\nusers 25\n' > "$PRETEND_AWS/restored"
}
restore() { bash "$script" "$@" > "$work/output" 2>&1 <<< "${typed:-live-auctions-api-qa}"; }
nothing_changed() {
  if grep -qE '^(iam|ec2|ssm send)' "$PRETEND_AWS/calls"; then fail "$1: nothing may change"; fi
}
clean() { # the end of every case that started
  [ ! -e "$PRETEND_AWS/permission" ] || fail "$1: the permission must be removed"
  [ ! -e "$PRETEND_AWS/stopped" ] || fail "$1: the API must be running"
  if grep -q signature "$work/output"; then fail "$1: the address of the copy must not be printed"; fi
}
steps() { sed -E 's/docker ps .*docker (stop|start)$/\1/; s|/usr/local/bin/||; s/^curl .* \| /curl | /' "$PRETEND_AWS/commands" | xargs -d '\n' -I {} printf '%s; ' {}; }

new_case
for wrong in "" "test" "qa --replce" "qa ../other.dump" "qa $good $old"; do
  # shellcheck disable=SC2086
  if restore $wrong; then fail "It must reject: $wrong"; fi
done
[ ! -e "$PRETEND_AWS/calls" ] || fail "A wrong command must not call AWS"

restore qa || fail "The restore failed"
clean "Good case"
[ "$(steps)" = "count-rows; stop; curl | restore-database; start; " ] || fail "Wrong steps: $(steps)"
grep -q "s3 presign s3://live-auctions-backups-123/qa/$good " "$PRETEND_AWS/calls" || fail "It must take the newest copy with data"
for text in "$good" "users: 25 rows" live-auctions-api-qa; do grep -q "$text" "$work/output" || fail "It must show $text"; done
if grep -qE 'GetParameter|:\*' <<< "$(grep put-role-policy "$PRETEND_AWS/calls")"; then fail "The permission must not read passwords"; fi
new_case
restore qa "$old" && grep -q "s3 presign s3://live-auctions-backups-123/qa/$old " "$PRETEND_AWS/calls" || fail "It must take the copy that is given"
echo "Restores the newest copy with data, or the one that is given: ok"

new_case
if restore qa "$newest"; then fail "A copy without rows must stop it"; fi
nothing_changed "Empty copy"
for copy in "$good" "$old"; do echo 0 > "$PRETEND_AWS/copies/$copy"; done
if restore qa; then fail "Without a copy with data it must stop"; fi
nothing_changed "No copy with data"
new_case
if typed=qa restore qa; then fail "A wrong name must stop it"; fi
nothing_changed "Wrong name"
new_case
echo None > "$PRETEND_AWS/version"
if restore qa; then fail "Without the environment it must stop"; fi
nothing_changed "No environment"
new_case
echo live-auctions-qa-ha > "$PRETEND_AWS/current"
if restore qa; then fail "If the data is in the other environment it must stop"; fi
nothing_changed "Other environment"
echo "Changes nothing with an empty copy, a wrong name or a wrong environment: ok"

new_case
printf 'auctions 1\nflyway_schema_history 4\nusers 0\n' > "$PRETEND_AWS/rows"
if restore qa; then fail "A database with data must stop it"; fi
clean "Database with data"
[ "$(steps)" = "count-rows; " ] || fail "A database with data must not stop the API: $(steps)"
restore qa --replace || fail "--replace failed"
clean "Replace"
[ "$(steps)" = "count-rows; count-rows; stop; BACKUP_TARGET=s3://live-auctions-backups-123/qa-replaced backup-database; curl | restore-database --replace; start; " ] \
  || fail "--replace must first copy what it deletes: $(steps)"
echo "Replaces data only when it is asked, and keeps a copy: ok"

for result in Failed InProgress; do
  new_case
  echo "$result" > "$PRETEND_AWS/restore-result"
  if restore qa; then fail "A restore that ends as $result must stop it"; fi
  clean "Restore $result"
done
grep -q "restore-database; cancel; start; $" <<< "$(steps)" || fail "A slow restore ends before the API starts: $(steps)"
new_case
status=0
bash -c 'echo $$ > "$PRETEND_AWS/interrupt"; exec bash "$0" qa' "$script" > "$work/output" 2>&1 <<< live-auctions-api-qa || status=$?
[ "$status" = 130 ] || fail "The interruption must stop it, not $status"
clean "Interrupted"
grep -q "restore-database; cancel; start; $" <<< "$(steps)" || fail "An interrupted restore ends before the API starts: $(steps)"
new_case
sed -i 's/users 25/users 24/' "$PRETEND_AWS/restored"
if restore qa; then fail "Different rows must be reported"; fi
clean "Different rows"
new_case
touch "$PRETEND_AWS/down"
if restore qa; then fail "An API that does not start must be reported"; fi
clean "API down"
echo "After a failure or Ctrl+C the API runs and the permission is gone: ok"

new_case
touch "$PRETEND_AWS/offline"
restore qa || fail "A server that does not answer must be restarted"
clean "Restarted"
grep -q "^reboot; count-rows; stop; " <<< "$(steps)" || fail "It must restart the server once, first: $(steps)"
new_case
touch "$PRETEND_AWS/offline" "$PRETEND_AWS/broken"
if restore qa; then fail "Without the server it must stop"; fi
clean "No server"
[ "$(steps)" = "reboot; " ] || fail "Without the server it must send no command: $(steps)"
echo "Restarts a server that does not see the permission: ok"
