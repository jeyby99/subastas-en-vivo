#!/usr/bin/env bash
# Runs infra/beanstalk/create-gateway.sh (GPW-200) against a pretend AWS that remembers what was created
# and which rules the load balancer has. It needs no account and creates nothing:
#
#   bash scripts/check-gateway.sh
#
# It does not prove that the gateway reaches the load balancer: the first run in QA does.
set -euo pipefail

script=$(cd "$(dirname "$0")/.." && pwd)/infra/beanstalk/create-gateway.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "::error::$1"; cat "$work/output" 2> /dev/null || true; exit 1; }

mkdir -p "$work/bin" "$work/aws"
# The API answers through the gateway if its secret is the one of the rule, and directly unless the
# blocking rule exists.
cat > "$work/bin/curl" <<'STUB'
#!/usr/bin/env bash
cd "$PRETEND_AWS"
case "$*" in
  *execute-api*)
    secret=$(sed -nE 's/.*X-Origin-Verify": "([^"]*)".*/\1/p' integration)
    if [ -e gateway-down ]; then printf 503
    elif [ -e rule-443-10 ] && ! grep -q "\"$secret\"" rule-443-10; then printf 403
    else printf 200; fi ;;
  *grupo2qa.programacionwebuce.net) cat page ;;
  *) [ ! -e interrupt ] || kill -TERM "$(cat interrupt)"
    if [ -e "$PRETEND_AWS/rule-443-20" ] && [ ! -e "$PRETEND_AWS/rule-ignored" ]; then printf 403; else printf 200; fi ;;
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
has() { if [ -e "$state/$1" ]; then echo "$2"; else echo None; fi; }
case "$1 $2" in
  "elasticbeanstalk describe-environment-resources") has balancer balancer-arn ;;
  "elasticbeanstalk describe-configuration-settings") cat "$state/known-secret" 2> /dev/null || echo None ;;
  "elasticbeanstalk update-environment")
    file=$(value --option-settings "$@"); cp "${file#file://}" "$state/property"
    [ -e "$state/rolled-back" ] || sed -nE 's/.*"Value": "([^"]+)".*/\1/p' "$state/property" > "$state/known-secret" ;;
  "elasticbeanstalk wait") ;;
  "elbv2 describe-listeners") case "$*" in *'`443`'*) has https listener-443 ;; *) echo listener-80 ;; esac ;;
  "elbv2 describe-load-balancers")
    case "$*" in *DNSName*) echo balancer.example.test ;; *) printf 'vpc-1\tsubnet-a subnet-b\n' ;; esac ;;
  "elbv2 describe-target-groups") echo group-arn ;;
  "elbv2 describe-rules")
    [ ! -e "$state/lookup-denied" ] || { echo "Throttling" >&2; exit 254; }
    name=rule-$(value --listener-arn "$@" | sed 's/listener-//')-$(sed -E "s/.*Priority=='([0-9]+)'.*/\1/" <<< "$*")
    has "$name" "$name" ;;
  "elbv2 create-rule")
    name=rule-$(value --listener-arn "$@" | sed 's/listener-//')-$(value --priority "$@")
    [ ! -e "$state/refuse-$name" ] || { echo "Refused" >&2; exit 254; }
    conditions=$(value --conditions "$@")
    if [[ "$conditions" == file://* ]]; then cat "${conditions#file://}" > "$state/$name"; else touch "$state/$name"; fi ;;
  "elbv2 delete-rule")
    if [ -e "$state/delete-denied" ] && [[ "$*" == *-20 ]]; then echo "AccessDenied" >&2; exit 254; fi
    rm "$state/$(value --rule-arn "$@")" ;;
  "ec2 describe-security-groups") has group sg-gateway ;;
  "ec2 create-security-group") touch "$state/group"; echo sg-gateway ;;
  "ssm put-parameter") file=$(value --cli-input-json "$@"); cp "${file#file://}" "$state/secret" ;;
  "ssm get-parameter")
    case "$*" in
      *--with-decryption*) [ ! -e "$state/secret-denied" ] || { echo "AccessDenied" >&2; exit 254; }
        sed -E 's/.*"Value": "([^"]+)".*/\1/' "$state/secret" ;;
      *) if [ -e "$state/secret" ]; then echo name; else echo "(ParameterNotFound)" >&2; exit 254; fi ;;
    esac ;;
  "apigatewayv2 get-vpc-link") cat "$state/link-status" ;;
  "apigatewayv2 get-vpc-links") has link link-1 ;;
  "apigatewayv2 get-apis") has api api-1 ;;
  "apigatewayv2 get-integrations") has integration integration-1 ;;
  "apigatewayv2 get-routes") has route route-1 ;;
  "apigatewayv2 get-stages") has stage qa ;;
  "apigatewayv2 create-vpc-link") touch "$state/link"; echo link-1 ;;
  "apigatewayv2 create-api") touch "$state/api"; echo api-1 ;;
  "apigatewayv2 create-integration" | "apigatewayv2 update-integration")
    file=$(value --request-parameters "$@"); cp "${file#file://}" "$state/integration"; echo integration-1 ;;
  "apigatewayv2 create-route") touch "$state/route" ;;
  "apigatewayv2 create-stage") touch "$state/stage" ;;
  *) echo "Unexpected: aws $*" >&2; exit 1 ;;
esac
STUB
chmod +x "$work/bin/aws" "$work/bin/curl"
export PATH="$work/bin:$PATH" PRETEND_AWS=$work/aws WAIT_SECONDS=0 WAIT_TRIES=2
state=$PRETEND_AWS calls=$PRETEND_AWS/calls
echo AVAILABLE > "$state/link-status"
gateway() {
  local status=0
  bash "$script" "$@" > "$work/output" 2>&1 || status=$?
  cat "$work/output" >> "$work/every-output"
  return "$status"
}
changes() { grep -cE '^[a-z0-9]+ (create|put|delete|update)-' "$calls" || true; }
rules() { (cd "$state" && find . -name 'rule-[0-9]*' | sort | tr -d '\n'); }

if gateway qa --aply; then fail "A misspelled option must stop it"; fi
if gateway qa --apply; then fail "Without a load balancer it must stop"; fi
touch "$state/balancer"
if gateway qa --apply; then fail "Without HTTPS it must stop"; fi
grep -q "HTTPS" "$work/output" || fail "It must say that HTTPS is missing"
touch "$state/https"
gateway qa || fail "The preview failed"
[ "$(changes)" = 0 ] || fail "Without --apply nothing may be created"
if gateway qa --close; then fail "Without a gateway --close must stop"; fi
[ "$(changes)" = 0 ] || fail "Without a gateway --close must change nothing"
echo "Creates nothing before its time: ok"

echo FAILED > "$state/link-status"
if gateway qa --apply; then fail "A failed VPC link must stop it"; fi
[ ! -e "$state/api" ] || fail "A failed VPC link must stop it before the gateway"
echo AVAILABLE > "$state/link-status"
touch "$state/secret-denied"
if gateway qa --apply; then fail "Without the secret it must stop"; fi
[ ! -e "$state/integration" ] || fail "It must not send an empty secret"
rm "$state/secret-denied"
touch "$state/gateway-down"
if gateway qa --apply; then fail "If the gateway does not answer it must fail"; fi
[ ! -e "$state/property" ] || fail "It must not touch the servers while the gateway does not answer"
rm "$state/gateway-down"
touch "$state/rolled-back"
if gateway qa --apply; then fail "If the API does not get the secret it must fail"; fi
rm "$state/rolled-back"
gateway qa --apply || fail "The creation failed"
[ -z "$(rules)" ] || fail "--apply must not touch the rules of the load balancer"
grep "create-integration" "$calls" | grep -e "--integration-uri listener-443" \
  | grep -q "ServerNameToVerify=grupo2qa.programacionwebuce.net" || fail "The gateway must use HTTPS and verify the domain"
python3 - "$state/integration" "$state/secret" <<'PY' || fail "The headers of the gateway are wrong"
import json, sys

headers, secret = (json.load(open(path)) for path in sys.argv[1:])
assert len(secret["Value"]) == 64
assert headers == {
    "overwrite:path": "$request.path",
    "overwrite:header.X-Client-Ip": "$context.identity.sourceIp",
    "overwrite:header.X-Origin-Verify": secret["Value"],
}
PY
python3 - "$state/property" "$state/secret" <<'PY' || fail "The API must get the secret of the gateway, and nothing else"
import json, sys

options, secret = (json.load(open(path)) for path in sys.argv[1:])
assert options == [{"Namespace": "aws:elasticbeanstalk:application:environment",
                    "OptionName": "APP_GATEWAY_SECRET", "Value": secret["Value"]}]
PY
if grep "update-environment" "$calls" | grep -qv -e '--environment-name live-auctions-qa-ha '; then
  fail "Only the new environment may change"
fi
grep "create-stage" "$calls" | grep -q "ThrottlingRateLimit=50,ThrottlingBurstLimit=100" || fail "The gateway needs its limits"
created() { grep -cE '^([a-z0-9]+ (create|put)-|elasticbeanstalk update-)' "$calls"; }
before=$(created)
gateway qa --apply || fail "The second run failed"
[ "$(created)" = "$before" ] || fail "A second run must create nothing"
rm "$state/secret"
gateway qa --apply || fail "The run with a new secret failed"
grep -q "$(sed -E 's/.*"Value": "([^"]+)".*/\1/' "$state/secret")" "$state/integration" || fail "The gateway must get the new secret"
grep -q "$(cat "$state/known-secret")" "$state/integration" || fail "The API must get the new secret"
echo "Creates the gateway once, with HTTPS and its own headers, and gives its secret to the API: ok"

echo '<meta content="connect-src self">' > "$state/page"
if gateway qa --close; then fail "While the web does not call the gateway --close must stop"; fi
[ -z "$(rules)" ] || fail "While the web does not call the gateway --close must block nothing"
echo '<meta content="connect-src https://api-1.execute-api.us-east-1.amazonaws.com">' > "$state/page"
gateway qa --close || fail "--close failed"
[ "$(rules)" = "./rule-443-10./rule-443-20./rule-80-20" ] || fail "--close: wrong rules: $(rules)"
secret=$(sed -E 's/.*"Value": "([^"]+)".*/\1/' "$state/secret")
grep -q "\"X-Origin-Verify\", \"Values\": \[\"$secret\"\]" "$state/rule-443-10" || fail "The rule must ask for the secret"
[ "$(grep -n 'create-rule.*--priority 10' "$calls" | cut -d: -f1)" -lt \
  "$(grep -n 'create-rule.*--priority 20' "$calls" | head -n 1 | cut -d: -f1)" ] || fail "First let the gateway in, then block"
gateway qa --close || fail "A second --close must work"
rm "$state/https"
gateway qa --open || fail "--open must work also without HTTPS"
touch "$state/https"
gateway qa --open || fail "--open failed"
[ -z "$(rules)" ] || fail "--open must remove the rules: $(rules)"
echo "Closes and opens the direct way: ok"

touch "$state/gateway-down"
before=$(changes)
if gateway qa --close; then fail "With the gateway down --close must stop"; fi
[ "$(changes)" = "$before" ] || fail "With the gateway down --close must change nothing"
rm "$state/gateway-down"
touch "$state/rule-ignored"
if gateway qa --close; then fail "If the direct way still answers, --close must fail"; fi
[ -z "$(rules)" ] || fail "A failed --close must undo itself"
rm "$state/rule-ignored"
touch "$state/refuse-rule-80-20"
if gateway qa --close; then fail "If AWS refuses a rule --close must fail"; fi
[ -z "$(rules)" ] || fail "If AWS refuses a rule --close must undo itself: $(rules)"
rm "$state/refuse-rule-80-20"
sed -i "s/X-Origin-Verify\": \"[^\"]*/X-Origin-Verify\": \"another/" "$state/integration"
if gateway qa --close; then fail "If the gateway stops working after the close it must fail"; fi
[ -z "$(rules)" ] || fail "If the gateway stops working after the close it must undo itself"
gateway qa --apply || fail "--apply must repair the secret of the gateway"
status=0
bash -c 'echo $$ > "$PRETEND_AWS/interrupt"; exec bash "$0" qa --close' "$script" > "$work/output" 2>&1 || status=$?
[ "$status" = 130 ] || fail "The interruption must stop it, not $status"
[ -z "$(rules)" ] || fail "An interrupted --close must undo itself: $(rules)"
rm "$state/interrupt"
gateway qa --close || fail "--close failed after the interruption"
closed=$(rules)
for problem in delete-denied lookup-denied; do
  touch "$state/$problem"
  if gateway qa --open; then fail "$problem: --open must say that /api is still closed"; fi
  [ "$(rules)" = "$closed" ] || fail "$problem: while /api is blocked the gateway must keep its way in: $(rules)"
  rm "$state/$problem"
done
mv "$state/secret" "$state/saved-secret"
cp "$state/integration" "$state/saved-integration"
if gateway qa --apply; then fail "While /api is closed --apply must not change the secret"; fi
cmp -s "$state/integration" "$state/saved-integration" || fail "While /api is closed the gateway must keep the secret of the rule"
[ ! -e "$state/secret" ] || fail "While /api is closed --apply must stop before it creates a secret"
mv "$state/saved-secret" "$state/secret"
gateway qa --open || fail "--open failed"
echo "Never leaves the web without an API: ok"

if grep -q "$secret" "$work/every-output" "$calls"; then fail "The secret must not be printed or be an argument"; fi
echo "Secret never shown: ok"
