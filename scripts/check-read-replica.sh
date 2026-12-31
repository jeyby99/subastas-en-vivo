#!/usr/bin/env bash
# Runs infra/beanstalk/create-read-replica.sh (GPW-227) against a pretend AWS that only remembers what was
# created. It needs no account and creates nothing:
#
#   bash scripts/check-read-replica.sh
#
# It does not prove that AWS accepts each option: the first run with the real account does.
set -euo pipefail

script=$(cd "$(dirname "$0")/.." && pwd)/infra/beanstalk/create-read-replica.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "::error::$1"; cat "$work/output" 2> /dev/null || true; exit 1; }

mkdir -p "$work/bin"
cat > "$work/bin/aws" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
state=$PRETEND_AWS
echo "$*" >> "$state/calls"
case "$1 $2" in
  "rds describe-db-instances")
    [ ! -e "$state/denied" ] || { echo "An error occurred (AccessDenied)" >&2; exit 254; }
    case "$*" in
      *"identifier live-auctions-qa-read "*) [ -e "$state/replica" ] || { echo "An error occurred (DBInstanceNotFound)" >&2; exit 254; } ;;
      *) [ -e "$state/primary" ] || { echo "An error occurred (DBInstanceNotFound)" >&2; exit 254; } ;;
    esac
    case "$*" in
      *Status*) echo available ;;
      *SecurityGroup*) echo sg-data ;;
      *Endpoint*) echo replica.example.test ;;
      *) echo name ;;
    esac ;;
  "rds create-db-instance-read-replica") touch "$state/replica" ;;
  "rds wait" | "elasticbeanstalk wait") ;;
  "elasticbeanstalk describe-environments") if [ -e "$state/environment" ]; then echo ha.example.test; else echo None; fi ;;
  "elasticbeanstalk describe-configuration-settings")
    [ ! -e "$state/throttled" ] || { echo "An error occurred (Throttling)" >&2; exit 254; }
    if [ -s "$state/url" ]; then cat "$state/url"; else echo None; fi ;;
  "elasticbeanstalk update-environment")
    [ ! -e "$state/rolled-back" ] || exit 0
    case "$*" in
      *--options-to-remove*) rm "$state/url" ;;
      *) sed -E 's/.*"Value": "([^"]+)".*/\1/' "${!##file://}" > "$state/url" ;;
    esac ;;
  *) echo "Unexpected: aws $*" >&2; exit 1 ;;
esac
STUB
cat > "$work/bin/curl" <<'STUB'
#!/usr/bin/env bash
state=$PRETEND_AWS
case "$*" in
  */health/api*) [ -e "$state/running" ] || exit 22; echo '{"status":"UP"}' ;;
  */api/auctions*)
    if [ -e "$state/closed" ]; then printf 'HTTP/1.1 403 Forbidden\r\n'; exit 0; fi
    if [ -s "$state/url" ] && [ ! -e "$state/unreachable" ]; then source=replica; else source=primary; fi
    printf 'HTTP/1.1 200 OK\r\nX-Read-Source: %s\r\n\r\n' "$source" ;;
esac
STUB
chmod +x "$work/bin/"*
export PATH="$work/bin:$PATH" PRETEND_AWS=$work/aws WAIT_TRIES=2 WAIT_SECONDS=0
mkdir "$PRETEND_AWS"
calls=$PRETEND_AWS/calls
touch "$calls"
replica() { bash "$script" "$@" > "$work/output" 2>&1; }
changes() { grep -cE '^[a-z]+ (create|update|delete|modify)-' "$calls" || true; }

if replica test; then fail "Only qa and prod are valid"; fi
if replica qa --aply; then fail "A misspelled option must stop the script"; fi
if replica qa --apply; then fail "Without the primary it must stop"; fi
touch "$PRETEND_AWS/primary" "$PRETEND_AWS/environment" "$PRETEND_AWS/running" "$PRETEND_AWS/denied"
if replica qa --apply; then fail "A denied question must stop the script"; fi
rm "$PRETEND_AWS/denied"
replica qa || fail "The preview failed"
grep -q "Nothing was changed" "$work/output" || fail "The preview must say that it changed nothing"
[ "$(changes)" = 0 ] || fail "Nothing may change before its time"
echo "Changes nothing before its time: ok"

rm "$PRETEND_AWS/running"
if replica qa --apply; then fail "With the API stopped it must say that it did not finish"; fi
if grep -q update-environment "$calls"; then fail "It must not start an API that move-data.sh stopped"; fi
if replica qa --off; then fail "--off must not start it either"; fi
if grep -q update-environment "$calls"; then fail "--off must not start it either"; fi
touch "$PRETEND_AWS/running"
echo "Never starts an API that is stopped: ok"

replica qa --apply || fail "The creation failed"
grep create-db-instance-read-replica "$calls" | grep -e '--no-publicly-accessible' | grep -e '--source-db-instance-identifier live-auctions-qa ' \
  | grep -qe '--vpc-security-group-ids sg-data' || fail "The replica must be private, and only for the instances"
[ "$(cat "$PRETEND_AWS/url")" = "jdbc:postgresql://replica.example.test:5432/live_auctions?sslmode=require" ] \
  || fail "The API must get the address of the replica, with an encrypted connection"
[ "$(grep -c create-db "$calls")" = 1 ] || fail "It must create one replica"
if grep -E '(create|update)-' "$calls" | grep -qE 'prod|environment-name live-auctions-api-qa'; then fail "Only QA with two instances may change"; fi
before=$(changes)
replica qa --apply || fail "The second run failed"
[ "$(changes)" = "$before" ] || fail "A second run must change nothing"
touch "$PRETEND_AWS/closed"
replica qa --apply || fail "With /api closed it must finish"
grep -q "answer of the gateway" "$work/output" || fail "With /api closed it must say how to check it"
rm "$PRETEND_AWS/closed"
echo "Creates it once and sends the queries to it: ok"

touch "$PRETEND_AWS/unreachable"
if replica qa --apply; then fail "If the API still reads the primary it must say so"; fi
rm "$PRETEND_AWS/unreachable"
touch "$PRETEND_AWS/throttled"
if replica qa --off; then fail "--off must stop when AWS does not say where the API reads"; fi
rm "$PRETEND_AWS/throttled"
replica qa --off || fail "--off failed"
[ ! -e "$PRETEND_AWS/url" ] || fail "--off must send the queries to the primary"
touch "$PRETEND_AWS/rolled-back"
if replica qa --apply; then fail "If the environment does not take the change it must fail"; fi
echo "Says when it does not work, and goes back: ok"
