#!/usr/bin/env bash
# E-mails the team when failed sign-ins grow in QA or PROD (GPW-127), when a charge fails, when too many
# requests fail and when a user passes the bid limit again and again (GPW-91). The account owner runs it once
# per environment in AWS CloudShell (us-east-1), after the environment runs a version with both tasks:
#
#   bash enable-alerts.sh qa|prod <e-mail> [<e-mail>...]
#   bash enable-alerts.sh qa --test     # later: fails to sign in 20 times and waits for the alarm
#
# Changing the settings may restart the app, and then /api answers 502 for about a minute. Each address
# gets a message from AWS and must confirm it; an unconfirmed address receives nothing. Running it again
# is safe: it changes only what is different.
set -euo pipefail

usage() { echo "Usage: bash enable-alerts.sh qa|prod <e-mail>... | qa --test" >&2; exit 2; }
stop() { echo "$1" >&2; exit 1; }
case "${1:-}" in
  qa) ENV_NAME=live-auctions-api-qa ;;
  prod) ENV_NAME=live-auctions-prod ;;
  *) usage ;;
esac
TARGET=$1
shift
[ $# -gt 0 ] || usage
if [ "$*" = --test ]; then
  [ "$TARGET" = qa ] || usage
else
  for address in "$@"; do
    [[ "$address" =~ ^[^@[:space:]-][^@[:space:]]*@[^@[:space:]]+\.[^@[:space:]]+$ ]] || usage
  done
fi
export AWS_DEFAULT_REGION=us-east-1 AWS_PAGER=""
ALARM=live-auctions-$TARGET-failed-sign-ins TOPIC=live-auctions-$TARGET-alerts
WAIT_SECONDS=${WAIT_SECONDS:-15}

# GPW-91: one line in 5 minutes is enough for an e-mail. Each event of the API is one row here, with the
# name of its metric and a description, which AWS puts in the e-mail.
EVENTS=(
  "CHARGE_FAILED|ChargeFailed|A charge failed"
  "ERROR_RATE_HIGH|ErrorRateHigh|More than 5% of the requests failed"
  "BID_LIMIT_REPEATED|BidLimitRepeated|A sign to check, not a proof of abuse: a user passed the bid limit in 3 different minutes"
)
# CHARGE_FAILED -> charge-failed. It is in the name of the alarm, and AWS puts that name in the subject.
name_of() { local name=${1,,}; echo "${name//_/-}"; }

# After the move to two instances (GPW-200), move-data.sh writes here which environment is in use.
if marker=$(aws ssm get-parameter --name "/live-auctions/$TARGET/current-environment" \
    --query Parameter.Value --output text 2>&1); then
  ENV_NAME=$marker
elif [[ "$marker" != *ParameterNotFound* ]]; then
  stop "AWS does not say which environment is in use: $marker"
fi

# The log of the containers. The API writes one JSON object per line there.
find_log() {
  aws logs describe-log-groups --log-group-name-prefix "/aws/elasticbeanstalk/$ENV_NAME/" \
    --query "logGroups[?ends_with(logGroupName, 'stdouterr.log')].logGroupName | [0]" --output text
}

if [ "$1" = --test ]; then
  topic=arn:aws:sns:$AWS_DEFAULT_REGION:$(aws sts get-caller-identity --query Account --output text):$TOPIC
  pending=$(aws sns list-subscriptions-by-topic --topic-arn "$topic" --query 'Subscriptions[].SubscriptionArn' --output text)
  [[ "$pending" == *arn:* && "$pending" != *PendingConfirmation* ]] \
    || stop "Somebody has not confirmed the message of AWS yet. Ask them, or remove that address in SNS."
  log=$(find_log)
  [ "$log" != None ] || stop "$ENV_NAME does not send its logs. Run first: bash enable-alerts.sh $TARGET <e-mail>..."

  address=$(aws elasticbeanstalk describe-environments --environment-names "$ENV_NAME" \
    --query 'Environments[0].EndpointURL' --output text)
  echo "1/3 Fails to sign in 20 times in $ENV_NAME, in 2 minutes. This computer cannot sign in there for 15 minutes"
  since=$(date +%s)000
  for try in $(seq 20); do # one address each: after 5 failures the API blocks the address
    code=$(curl -sS -m 15 -o /dev/null -w '%{http_code}' -H 'Content-Type: application/json' \
      -d "{\"email\":\"alarm-test-$since-$try@example.com\",\"password\":\"not-a-real-password\"}" \
      "http://$address/api/auth/login") || true
    [ "$code" = 401 ] || stop "Try $try answered $code, not 401. With 429, wait 15 minutes and repeat."
    sleep 7 # the API accepts 10 writes a minute from one address (GPW-226)
  done

  echo "2/3 Waits for the 20 lines in $log"
  lines=0
  for _ in $(seq 20); do
    lines=$(aws logs filter-log-events --log-group-name "$log" --filter-pattern '"event SIGN_IN_FAILED"' \
      --start-time "$since" --query 'events[].eventId' --output text | wc -w)
    [ "$lines" -lt 20 ] || break
    sleep "$WAIT_SECONDS"
  done
  [ "$lines" -ge 20 ] || stop "Only $lines lines arrived: the API log does not reach CloudWatch."

  echo "3/3 Waits for the alarm, up to 10 minutes"
  for _ in $(seq 40); do
    state=$(aws cloudwatch describe-alarms --alarm-names "$ALARM" --query 'MetricAlarms[0].StateValue' --output text)
    [ "$state" != ALARM ] || { echo "The alarm fired. Check that the e-mail reached everybody."; exit 0; }
    sleep "$WAIT_SECONDS"
  done
  stop "The lines arrived, but the alarm did not fire. Look at the metric SignInFailed-$TARGET in CloudWatch."
fi

echo "1/4 $ENV_NAME sends its logs to CloudWatch, which keeps them 14 days"
logs=Namespace=aws:elasticbeanstalk:cloudwatch:logs
aws elasticbeanstalk update-environment --environment-name "$ENV_NAME" --option-settings \
  "$logs,OptionName=StreamLogs,Value=true" "$logs,OptionName=RetentionInDays,Value=14" \
  "$logs,OptionName=DeleteOnTerminate,Value=false" > /dev/null
aws elasticbeanstalk wait environment-updated --environment-names "$ENV_NAME"
log=None
for _ in $(seq 20); do
  log=$(find_log)
  [ "$log" = None ] || break
  sleep "$WAIT_SECONDS"
done
[ "$log" != None ] || stop "The log of the containers is not in CloudWatch. See the events of $ENV_NAME in the console."

echo "2/4 Counts the failed sign-ins and the events of GPW-91"
# The phrase of the message, not only the event: the addresses that the visitors ask for are also in this log.
aws logs put-metric-filter --log-group-name "$log" --filter-name sign-in-failed --filter-pattern '"event SIGN_IN_FAILED"' \
  --metric-transformations "metricName=SignInFailed-$TARGET,metricNamespace=LiveAuctions,metricValue=1,defaultValue=0"
for row in "${EVENTS[@]}"; do
  IFS='|' read -r event metric _ <<< "$row"
  aws logs put-metric-filter --log-group-name "$log" --filter-name "$(name_of "$event")" --filter-pattern "\"event $event\"" \
    --metric-transformations "metricName=$metric-$TARGET,metricNamespace=LiveAuctions,metricValue=1,defaultValue=0"
done

echo "3/4 E-mails: $# addresses. Each one must confirm the message that AWS sends now"
topic=$(aws sns create-topic --name "$TOPIC" --query TopicArn --output text)
for address in "$@"; do
  aws sns subscribe --topic-arn "$topic" --protocol email --notification-endpoint "$address" > /dev/null
done

echo "4/4 Alarms"
aws cloudwatch put-metric-alarm --alarm-name "$ALARM" \
  --alarm-description "20 or more failed sign-ins in 5 minutes in ${TARGET^^} (GPW-127)" \
  --namespace LiveAuctions --metric-name "SignInFailed-$TARGET" --statistic Sum --period 300 --evaluation-periods 1 \
  --threshold 20 --comparison-operator GreaterThanOrEqualToThreshold --treat-missing-data notBreaching \
  --alarm-actions "$topic"
echo "  $ALARM"
for row in "${EVENTS[@]}"; do
  IFS='|' read -r event metric description <<< "$row"
  alarm=live-auctions-$TARGET-$(name_of "$event")
  aws cloudwatch put-metric-alarm --alarm-name "$alarm" --alarm-description "$description in ${TARGET^^} (GPW-91)" \
    --namespace LiveAuctions --metric-name "$metric-$TARGET" --statistic Sum --period 300 --evaluation-periods 1 \
    --threshold 1 --comparison-operator GreaterThanOrEqualToThreshold --treat-missing-data notBreaching \
    --alarm-actions "$topic"
  echo "  $alarm"
done
echo "Done.$([ "$TARGET" = prod ] || echo " When everybody has confirmed: bash enable-alerts.sh qa --test")"
