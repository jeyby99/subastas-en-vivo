#!/usr/bin/env bash
# Runs infra/beanstalk/enable-alerts.sh (GPW-127, GPW-91) against a pretend AWS. It needs no account, creates
# nothing and sends no e-mail:
#
#   bash scripts/check-alerts.sh
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "::error::$1"; cat "$work/output" 2> /dev/null || true; exit 1; }

mkdir -p "$work/bin"
cat > "$work/bin/curl" <<'STUB'
#!/usr/bin/env bash
cd "$PRETEND_AWS"
echo "$*" >> sign-ins
echo "$(($(cat clock) / 60))" >> minutes
# The API accepts 10 writes a minute from one address (GPW-226).
if [ -e blocked ] || [ "$(grep -cx "$(tail -1 minutes)" minutes)" -gt 10 ]; then printf 429; else printf 401; fi
STUB
cat > "$work/bin/sleep" <<'STUB'
#!/usr/bin/env bash
cd "$PRETEND_AWS"
echo "$(($(cat clock) + $1))" > clock
STUB
cat > "$work/bin/aws" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
cd "$PRETEND_AWS"
echo "$*" >> calls
log=/aws/elasticbeanstalk/$(cat environment)/var/log/eb-docker/containers/eb-current-app/stdouterr.log
case "$1 $2" in
  "ssm get-parameter")
    if [ -e denied ]; then echo "(AccessDeniedException)" >&2; exit 254; fi
    if [ ! -e marker ]; then echo "(ParameterNotFound)" >&2; exit 254; fi
    cat marker ;;
  "elasticbeanstalk update-environment" | "elasticbeanstalk wait") ;;
  "elasticbeanstalk describe-environments") echo 198.51.100.7 ;;
  "logs describe-log-groups")
    [[ "$*" == *"--log-group-name-prefix /aws/elasticbeanstalk/$(cat environment)/ "* ]] || exit 1
    if [ -e no-group ]; then echo None; elif [ -e late ]; then rm late; echo None; else echo "$log"; fi ;;
  "logs put-metric-filter") # accepts only an exact phrase that is in one of the real lines, and in no other
    while [ "$1" != --filter-pattern ]; do shift; done
    [[ "$2" =~ ^\"([^\"]+)\"$ ]] || { echo "Not an exact phrase: $2" >&2; exit 1; }
    found=$(grep -cF -- "${BASH_REMATCH[1]}" lines) || true
    [ "$found" = 1 ] || { echo "$2 is in $found lines of the log, not in 1" >&2; exit 1; } ;;
  "cloudwatch put-metric-alarm") ;;
  "logs filter-log-events") [ -e no-lines ] || seq 20 ;;
  "sts get-caller-identity") echo 111122223333 ;;
  "sns create-topic") echo arn:aws:sns:us-east-1:111122223333:topic ;;
  "sns subscribe") echo "pending confirmation" ;;
  "sns list-subscriptions-by-topic") echo arn:aws:sns:subscription; [ ! -e unconfirmed ] || echo PendingConfirmation ;;
  "cloudwatch describe-alarms") if [ -e silent ]; then echo OK; else echo ALARM; fi ;;
  *) echo "Unexpected: aws $*" >&2; exit 1 ;;
esac
STUB
chmod +x "$work/bin/"*
export PATH="$work/bin:$PATH" PRETEND_AWS=$work/aws WAIT_SECONDS=0
calls=$PRETEND_AWS/calls

new_case() { # new_case [name of the environment]
  rm -rf "$PRETEND_AWS"
  mkdir "$PRETEND_AWS"
  touch "$calls" "$PRETEND_AWS/sign-ins"
  echo 0 > "$PRETEND_AWS/clock"
  echo "${1:-live-auctions-api-qa}" > "$PRETEND_AWS/environment"
  cp "$work/lines" "$PRETEND_AWS/lines"
}
# The log as it arrives: Docker Compose writes the container before the JSON of SecurityEventLog,
# ChargeFailedLog and ApiHealthTask, and Nginx writes the paths that a visitor invents.
cat > "$work/lines" <<'LINES'
api-1  | {"@timestamp":"2026-12-27T15:00:00Z","@version":"1","message":"Security event SIGN_IN_FAILED","level":"WARN","event":"SIGN_IN_FAILED","status":401,"method":"POST","path":"/api/auth/login"}
api-1  | {"@timestamp":"2026-12-27T15:00:01Z","@version":"1","message":"Payment event CHARGE_FAILED","level":"WARN","event":"CHARGE_FAILED","auctionId":"00000000-0000-0001-0000-000000000001","attemptId":"00000000-0000-0001-0000-000000000002","reason":"declined"}
api-1  | {"@timestamp":"2026-12-27T15:00:02Z","@version":"1","message":"API event ERROR_RATE_HIGH","level":"WARN","event":"ERROR_RATE_HIGH","requests":30,"serverErrors":2}
api-1  | {"@timestamp":"2026-12-27T15:00:03Z","@version":"1","message":"API event API_STATS","level":"INFO","event":"API_STATS","requests":30,"serverErrors":0,"averageMs":12,"liveConnections":3}
api-1  | {"@timestamp":"2026-12-27T15:00:03Z","@version":"1","message":"Security event BID_LIMIT_REPEATED","level":"WARN","event":"BID_LIMIT_REPEATED","userId":"00000000-0000-0001-0000-000000000003"}
api-1  | {"@timestamp":"2026-12-27T15:00:03Z","@version":"1","message":"Security event RATE_LIMITED","level":"WARN","event":"RATE_LIMITED","status":429,"method":"POST","path":"/api/auctions/BID_LIMIT_REPEATED/bids"}
web-1  | 198.51.100.9 - - [27/Dec/2026:15:00:04 +0000] "GET /CHARGE_FAILED HTTP/1.1" 200 512 "-" "a-visitor"
web-1  | 198.51.100.9 - - [27/Dec/2026:15:00:05 +0000] "GET /ERROR_RATE_HIGH HTTP/1.1" 200 512 "-" "a-visitor"
LINES
alerts() { bash "$root/infra/beanstalk/enable-alerts.sh" "$@" > "$work/output" 2>&1; }

new_case
for wrong in "" "test a@example.com" "qa" "qa not-an-address" "qa --test a@example.com" "prod --test"; do
  # shellcheck disable=SC2086
  if alerts $wrong; then fail "It must reject: $wrong"; fi
done
[ ! -s "$calls" ] || fail "A wrong command must not reach AWS"
echo "Rejects a wrong command: ok"

new_case
touch "$PRETEND_AWS/late" # the log group appears some seconds after the update
alerts qa ana@example.com luis@example.com || fail "It failed"
grep -vE '^(ssm|logs describe)' "$calls" > "$work/steps"
diff "$work/steps" - <<'STEPS' || fail "The steps are not the expected ones"
elasticbeanstalk update-environment --environment-name live-auctions-api-qa --option-settings Namespace=aws:elasticbeanstalk:cloudwatch:logs,OptionName=StreamLogs,Value=true Namespace=aws:elasticbeanstalk:cloudwatch:logs,OptionName=RetentionInDays,Value=14 Namespace=aws:elasticbeanstalk:cloudwatch:logs,OptionName=DeleteOnTerminate,Value=false
elasticbeanstalk wait environment-updated --environment-names live-auctions-api-qa
logs put-metric-filter --log-group-name /aws/elasticbeanstalk/live-auctions-api-qa/var/log/eb-docker/containers/eb-current-app/stdouterr.log --filter-name sign-in-failed --filter-pattern "event SIGN_IN_FAILED" --metric-transformations metricName=SignInFailed-qa,metricNamespace=LiveAuctions,metricValue=1,defaultValue=0
logs put-metric-filter --log-group-name /aws/elasticbeanstalk/live-auctions-api-qa/var/log/eb-docker/containers/eb-current-app/stdouterr.log --filter-name charge-failed --filter-pattern "event CHARGE_FAILED" --metric-transformations metricName=ChargeFailed-qa,metricNamespace=LiveAuctions,metricValue=1,defaultValue=0
logs put-metric-filter --log-group-name /aws/elasticbeanstalk/live-auctions-api-qa/var/log/eb-docker/containers/eb-current-app/stdouterr.log --filter-name error-rate-high --filter-pattern "event ERROR_RATE_HIGH" --metric-transformations metricName=ErrorRateHigh-qa,metricNamespace=LiveAuctions,metricValue=1,defaultValue=0
logs put-metric-filter --log-group-name /aws/elasticbeanstalk/live-auctions-api-qa/var/log/eb-docker/containers/eb-current-app/stdouterr.log --filter-name bid-limit-repeated --filter-pattern "event BID_LIMIT_REPEATED" --metric-transformations metricName=BidLimitRepeated-qa,metricNamespace=LiveAuctions,metricValue=1,defaultValue=0
sns create-topic --name live-auctions-qa-alerts --query TopicArn --output text
sns subscribe --topic-arn arn:aws:sns:us-east-1:111122223333:topic --protocol email --notification-endpoint ana@example.com
sns subscribe --topic-arn arn:aws:sns:us-east-1:111122223333:topic --protocol email --notification-endpoint luis@example.com
cloudwatch put-metric-alarm --alarm-name live-auctions-qa-failed-sign-ins --alarm-description 20 or more failed sign-ins in 5 minutes in QA (GPW-127) --namespace LiveAuctions --metric-name SignInFailed-qa --statistic Sum --period 300 --evaluation-periods 1 --threshold 20 --comparison-operator GreaterThanOrEqualToThreshold --treat-missing-data notBreaching --alarm-actions arn:aws:sns:us-east-1:111122223333:topic
cloudwatch put-metric-alarm --alarm-name live-auctions-qa-charge-failed --alarm-description A charge failed in QA (GPW-91) --namespace LiveAuctions --metric-name ChargeFailed-qa --statistic Sum --period 300 --evaluation-periods 1 --threshold 1 --comparison-operator GreaterThanOrEqualToThreshold --treat-missing-data notBreaching --alarm-actions arn:aws:sns:us-east-1:111122223333:topic
cloudwatch put-metric-alarm --alarm-name live-auctions-qa-error-rate-high --alarm-description More than 5% of the requests failed in QA (GPW-91) --namespace LiveAuctions --metric-name ErrorRateHigh-qa --statistic Sum --period 300 --evaluation-periods 1 --threshold 1 --comparison-operator GreaterThanOrEqualToThreshold --treat-missing-data notBreaching --alarm-actions arn:aws:sns:us-east-1:111122223333:topic
cloudwatch put-metric-alarm --alarm-name live-auctions-qa-bid-limit-repeated --alarm-description A sign to check, not a proof of abuse: a user passed the bid limit in 3 different minutes in QA (GPW-91) --namespace LiveAuctions --metric-name BidLimitRepeated-qa --statistic Sum --period 300 --evaluation-periods 1 --threshold 1 --comparison-operator GreaterThanOrEqualToThreshold --treat-missing-data notBreaching --alarm-actions arn:aws:sns:us-east-1:111122223333:topic
STEPS
if grep -q "example.com" "$work/output"; then fail "The addresses are personal data: it must not print them"; fi
echo "Logs, metrics, e-mails and alarms: ok"
cp "$calls" "$work/first"
: > "$calls"
alerts qa ana@example.com luis@example.com || fail "It failed the second time"
diff <(grep -v describe-log-groups "$work/first") <(grep -v describe-log-groups "$calls") \
  || fail "The second run must ask for the same, with the same names: AWS then changes nothing"
echo "Safe to run twice: ok"

new_case live-auctions-qa-ha
echo live-auctions-qa-ha > "$PRETEND_AWS/marker"
alerts qa ana@example.com || fail "It failed with the environment of two instances"
grep -q 'update-environment --environment-name live-auctions-qa-ha' "$calls" || fail "It must follow the environment in use"
new_case
touch "$PRETEND_AWS/denied"
if alerts qa ana@example.com; then fail "If AWS does not say which environment is in use it must stop"; fi
if grep -q update-environment "$calls"; then fail "It must stop before it changes anything"; fi
echo "Watches the environment in use: ok"

new_case
touch "$PRETEND_AWS/no-group"
if alerts qa ana@example.com; then fail "Without the log of the API there is nothing to watch: it must fail"; fi
if grep -q put-metric-alarm "$calls"; then fail "An alarm without logs looks fine and never fires"; fi
echo "No alarm without logs: ok"

# The name of the event is the same in the API and in the metric. The classes of GPW-91 come in other branches.
while read -r event class text; do
  file=$(find "$root/apps/api/src/main" -name "$class.java")
  if [ -z "$file" ] && [ "$class" != SecurityEventLog ]; then
    echo "::warning::$class is not in this branch yet: nothing writes $event"
    continue
  fi
  { grep -q "\"$event\"" "$file" && grep -qF "\"$text {}\"" "$file"; } \
    || fail "The API no longer writes \"$text $event\": change enable-alerts.sh too"
done <<'EVENTS'
SIGN_IN_FAILED SecurityEventLog Security event
CHARGE_FAILED ChargeFailedLog Payment event
ERROR_RATE_HIGH ApiHealthTask API event
BID_LIMIT_REPEATED BidLimitAlertFilter Security event
EVENTS

new_case
alerts qa --test || fail "The test failed"
[ "$(wc -l < "$PRETEND_AWS/sign-ins")" = 20 ] || fail "It must fail to sign in 20 times"
[ "$(grep -oE 'alarm-test-[0-9a-z-]+@example\.com' "$PRETEND_AWS/sign-ins" | sort -u | wc -l)" = 20 ] \
  || fail "Each address is blocked after 5 failures, so each try needs its own"
[ "$(cat "$PRETEND_AWS/clock")" -lt 300 ] || fail "The 20 tries must fit in the 5 minutes of the alarm"
grep -q 'filter-log-events .*"event SIGN_IN_FAILED"' "$calls" || fail "The test must look for the text that the alarm counts"
if grep -E '^[a-z0-9]+ (create|put|update|subscribe)' "$calls"; then fail "The test must change nothing"; fi
for problem in blocked no-lines unconfirmed silent; do
  new_case
  touch "$PRETEND_AWS/$problem"
  if alerts qa --test; then fail "$problem: the test must fail"; fi
done
echo "The test fires the alarm, or says what is wrong: ok"
