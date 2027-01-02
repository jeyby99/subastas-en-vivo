#!/usr/bin/env bash
# Puts Amazon API Gateway in front of /api of the environment with two instances of QA or PROD (GPW-200,
# GPW-199). The account owner runs it in AWS CloudShell (us-east-1), when create-ha-environment.sh has
# already added HTTPS to the load balancer:
#
#   bash create-gateway.sh qa            # shows what is missing; creates nothing
#   bash create-gateway.sh qa --apply    # creates it, calls the API through it and gives the API its secret
#   bash create-gateway.sh qa --close    # /api answers only through the gateway
#   bash create-gateway.sh qa --open     # undoes --close
#
# Use --close only when the web and the apps already call the gateway: until then it leaves them without
# an API. The secret that the gateway sends to the load balancer is created here and never printed.
set -euo pipefail
umask 077

TARGET=${1:-} MODE=${2:-}
case "$TARGET" in
  qa) DOMAIN=grupo2qa.programacionwebuce.net ;;
  prod) DOMAIN=grupo2prod.programacionwebuce.net ;;
  *) TARGET= ;;
esac
case "$MODE" in '' | --apply | --close | --open) ;; *) TARGET= ;; esac
[ -n "$TARGET" ] || { echo "Usage: bash create-gateway.sh qa|prod [--apply|--close|--open]" >&2; exit 2; }
export AWS_DEFAULT_REGION=us-east-1 AWS_PAGER=""

NAME=live-auctions-$TARGET-ha
SECRET_PARAMETER=/live-auctions/$TARGET/gateway-secret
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
# True if something is missing and must be created now. Without --apply it only says so.
missing() {
  if [ -n "$2" ]; then echo "  exists:  $1"; return 1; fi
  if [ "$MODE" = --apply ]; then echo "  create:  $1"; return 0; fi
  echo "  missing: $1"
  return 1
}
listener() {
  find_one aws elbv2 describe-listeners --load-balancer-arn "$balancer" \
    --query "Listeners[?Port==\`$1\`] | [0].ListenerArn"
}
rule() { # rule <listener> <priority>
  find_one aws elbv2 describe-rules --listener-arn "$1" --query "Rules[?Priority=='$2'] | [0].RuleArn"
}
status_of() { curl -s -o /dev/null -m 15 -w '%{http_code}' "$@" || true; }
# A new gateway, or a new rule, takes some seconds to work everywhere.
answers() { # answers <status> <curl options>
  local expected=$1 try
  shift
  for ((try = 0; try < ${WAIT_TRIES:-20}; try++)); do
    [ "$(status_of "$@")" != "$expected" ] || return 0
    sleep "${WAIT_SECONDS:-6}"
  done
  return 1
}

balancer=$(find_one aws elasticbeanstalk describe-environment-resources --environment-name "$NAME" \
  --query 'EnvironmentResources.LoadBalancers[0].Name')
[ -n "$balancer" ] || stop "The environment $NAME has no load balancer. Run create-ha-environment.sh $TARGET first"
# Fails if a rule stays, or if it cannot know it. While the rule that blocks is there, the one that lets
# the gateway in stays too.
open_direct() {
  local port priority found found_rule status=0
  for port in 80 443; do
    found=$(listener "$port") || { status=1; continue; }
    [ -n "$found" ] || continue
    for priority in 20 10; do
      found_rule=$(rule "$found" "$priority") || { status=1; break; }
      [ -z "$found_rule" ] || aws elbv2 delete-rule --rule-arn "$found_rule" || { status=1; break; }
    done
  done
  return "$status"
}
if [ "$MODE" = --open ]; then
  open_direct || stop "Some rule is still there. Run it again, or delete it in EC2 > Load balancers"
  echo "Done: /api answers again without the gateway"
  exit 0
fi

https=$(listener 443)
[ -n "$https" ] || stop "The load balancer has no HTTPS yet. Run create-ha-environment.sh $TARGET --apply again"
api=$(find_one aws apigatewayv2 get-apis --query "Items[?Name=='$NAME'] | [0].ApiId")
url=https://$api.execute-api.us-east-1.amazonaws.com/$TARGET
address=$(aws elbv2 describe-load-balancers --load-balancer-arns "$balancer" \
  --query 'LoadBalancers[0].DNSName' --output text)
# The load balancer, by the name of its certificate, also before the domain points to it.
direct=(--connect-to "$DOMAIN:443:$address:443" "https://$DOMAIN")
# Never sends an empty secret.
read_secret() {
  secret=$(aws ssm get-parameter --name "$SECRET_PARAMETER" --with-decryption --query Parameter.Value --output text)
  [ "${#secret}" = 64 ] || stop "The secret of $SECRET_PARAMETER is not valid"
}

if [ "$MODE" = --close ]; then
  [ -n "$api" ] || stop "There is no gateway yet: use --apply first"
  # From here, anything that is not a confirmed close opens the direct way again, also Ctrl+C.
  trap 'trap "" HUP INT TERM; open_direct || echo "WARNING: /api may be blocked. Run it with --open" >&2; rm -rf "$work"' EXIT
  trap 'exit 130' HUP INT TERM
  answers 200 "$url/api/auctions" || stop "The gateway does not answer: /api stays open without it"
  # The page lists the addresses that it may call (Content-Security-Policy).
  page=$(curl -fsS -m 15 "${direct[@]}")
  [[ "$page" == *"$api.execute-api"* ]] \
    || stop "The web of $NAME does not call this gateway yet (GPW-205): /api stays open without it"
  if [ -z "$(rule "$https" 10)" ]; then
    group=$(aws elbv2 describe-target-groups --load-balancer-arn "$balancer" \
      --query 'TargetGroups[0].TargetGroupArn' --output text)
    read_secret
    printf '[{"Field": "path-pattern", "Values": ["/api/*"]}, {"Field": "http-header", "HttpHeaderConfig":
      {"HttpHeaderName": "X-Origin-Verify", "Values": ["%s"]}}]' "$secret" > "$work/conditions.json"
    aws elbv2 create-rule --listener-arn "$https" --priority 10 --conditions "file://$work/conditions.json" \
      --actions "Type=forward,TargetGroupArn=$group" > /dev/null
  fi
  for port in 443 80; do
    found=$(listener "$port")
    if [ -n "$found" ] && [ -z "$(rule "$found" 20)" ]; then
      aws elbv2 create-rule --listener-arn "$found" --priority 20 --conditions 'Field=path-pattern,Values=/api/*' \
        --actions 'Type=fixed-response,FixedResponseConfig={StatusCode=403,ContentType=text/plain}' > /dev/null
    fi
  done
  if ! answers 403 "${direct[@]}/api/auctions" || ! answers 200 "$url/api/auctions"; then
    stop "It did not work, so /api answers again without the gateway"
  fi
  trap 'rm -rf "$work"' EXIT
  echo "Done: /api answers only through $url"
  echo "Check now the Android and Windows apps, CloudFront and the Stripe webhook"
  exit 0
fi

if [ "$MODE" = --apply ]; then
  # The rule of --close has the secret of that day: a new one in the gateway would leave no way in.
  closed=$(rule "$https" 10)
  [ -z "$closed" ] || stop "/api is closed. Use --open first, then --apply, and then --close"
fi
echo "Private connection from the gateway to the load balancer"
read -r vpc subnets <<< "$(aws elbv2 describe-load-balancers --load-balancer-arns "$balancer" --query \
  "LoadBalancers[0].[VpcId, join(' ', AvailabilityZones[].SubnetId)]" --output text)"
read -ra subnets <<< "$subnets"
group=$(find_one aws ec2 describe-security-groups --filters "Name=vpc-id,Values=$vpc" \
  "Name=group-name,Values=$NAME-gateway" --query 'SecurityGroups[0].GroupId')
if missing "security group $NAME-gateway, which nobody can enter" "$group"; then
  group=$(aws ec2 create-security-group --vpc-id "$vpc" --group-name "$NAME-gateway" \
    --description "From API Gateway to the load balancer of $TARGET (GPW-200)" --query GroupId --output text)
fi
link=$(find_one aws apigatewayv2 get-vpc-links --query "Items[?Name=='$NAME'] | [0].VpcLinkId")
if missing "VPC link" "$link"; then
  link=$(aws apigatewayv2 create-vpc-link --name "$NAME" --subnet-ids "${subnets[@]}" \
    --security-group-ids "$group" --tags "project=live-auctions,env=$TARGET" --query VpcLinkId --output text)
fi
if [ "$MODE" = --apply ]; then
  for ((try = 0; ; try++)); do
    state=$(aws apigatewayv2 get-vpc-link --vpc-link-id "$link" --query VpcLinkStatus --output text)
    [ "$state" = PENDING ] || break
    [ "$try" -lt 60 ] || stop "The VPC link is still not ready. Run it again in some minutes"
    sleep "${WAIT_SECONDS:-10}"
  done
  [ "$state" = AVAILABLE ] || stop "The VPC link is $state: look at it in the console, API Gateway > VPC links"
fi

echo "Gateway: /api/* with at most 50 requests a second, and 100 at once"
parameter=$(find_one aws ssm get-parameter --name "$SECRET_PARAMETER" --query Parameter.Name)
if missing "secret in Parameter Store ($SECRET_PARAMETER)" "$parameter"; then
  printf '{"Name": "%s", "Type": "SecureString", "Value": "%s"}' "$SECRET_PARAMETER" "$(openssl rand -hex 32)" \
    > "$work/parameter.json"
  aws ssm put-parameter --cli-input-json "file://$work/parameter.json" > /dev/null
fi
if missing "HTTP API $NAME" "$api"; then
  api=$(aws apigatewayv2 create-api --name "$NAME" --protocol-type HTTP \
    --description "Entry of /api of $TARGET (GPW-200)" --tags "project=live-auctions,env=$TARGET" \
    --query ApiId --output text)
fi
integration='' route='' stage=''
if [ -n "$api" ]; then
  integration=$(find_one aws apigatewayv2 get-integrations --api-id "$api" --query 'Items[0].IntegrationId')
  route=$(find_one aws apigatewayv2 get-routes --api-id "$api" --query 'Items[0].RouteId')
  stage=$(find_one aws apigatewayv2 get-stages --api-id "$api" --query 'Items[0].StageName')
fi
# If it exists it is updated: the load balancer or the secret may be new.
missing "integration with the HTTPS listener" "$integration" || true
if [ "$MODE" = --apply ]; then
  read_secret
  # "overwrite": what a client sends in these headers never arrives.
  printf '{"overwrite:path": "$request.path", "overwrite:header.X-Client-Ip": "$context.identity.sourceIp",
    "overwrite:header.X-Origin-Verify": "%s"}' "$secret" > "$work/headers.json"
  if [ -n "$integration" ]; then action=(update-integration --integration-id "$integration")
  else action=(create-integration); fi
  integration=$(aws apigatewayv2 "${action[@]}" --api-id "$api" --integration-type HTTP_PROXY \
    --integration-method ANY --connection-type VPC_LINK --connection-id "$link" --integration-uri "$https" \
    --tls-config "ServerNameToVerify=$DOMAIN" --payload-format-version 1.0 --timeout-in-millis 29000 \
    --request-parameters "file://$work/headers.json" --query IntegrationId --output text)
fi
if missing "route ANY /api/{proxy+}" "$route"; then
  aws apigatewayv2 create-route --api-id "$api" --route-key 'ANY /api/{proxy+}' \
    --target "integrations/$integration" > /dev/null
fi
if missing "stage $TARGET" "$stage"; then
  aws apigatewayv2 create-stage --api-id "$api" --stage-name "$TARGET" --auto-deploy \
    --default-route-settings ThrottlingRateLimit=50,ThrottlingBurstLimit=100 > /dev/null
fi
if [ "$MODE" != --apply ]; then
  echo "Nothing was created. To create what is missing: bash create-gateway.sh $TARGET --apply"
  exit 0
fi

url=https://$api.execute-api.us-east-1.amazonaws.com/$TARGET
answers 200 "$url/api/auctions" \
  || stop "$url/api/auctions does not answer 200. This connection may not work with a public load balancer:
GPW-199 (point 1) has the alternative, through the domain"

# Without the secret the API ignores X-Client-Ip and counts all the visitors as one (GPW-226). It comes after
# the check above because the change restarts the servers: an API that move-data.sh stopped must stay stopped.
known_secret() {
  find_one aws elasticbeanstalk describe-configuration-settings --application-name live-auctions \
    --environment-name "$NAME" --query \
    "ConfigurationSettings[0].OptionSettings[?OptionName=='APP_GATEWAY_SECRET'].Value | [0]"
}
known=$(known_secret)
if [ "$known" != "$secret" ]; then
  echo "Giving the secret to the API: its servers restart"
  printf '[{"Namespace": "aws:elasticbeanstalk:application:environment", "OptionName": "APP_GATEWAY_SECRET",
    "Value": "%s"}]' "$secret" > "$work/property.json"
  aws elasticbeanstalk update-environment --environment-name "$NAME" \
    --option-settings "file://$work/property.json" > /dev/null
fi
for try in 1 2 3; do # each wait gives up after about 7 minutes
  if aws elasticbeanstalk wait environment-updated --environment-names "$NAME"; then break; fi
  [ "$try" -lt 3 ] || stop "$NAME is still updating after 20 minutes. Look at its events, and run this again"
done
known=$(known_secret)
if [ "$known" != "$secret" ] || ! answers 200 "$url/api/auctions"; then
  stop "The API did not take the secret. Look at the events of $NAME, and run this again"
fi
echo "Ready: $url. The load balancer still answers /api without it, until --close"
