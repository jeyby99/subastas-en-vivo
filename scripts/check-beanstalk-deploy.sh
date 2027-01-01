#!/usr/bin/env bash
# Checks the deployment to Beanstalk (GPW-200) with a pretend AWS: no account, no cost. It must work
# with one server and with two behind a load balancer.
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "::error::$1"; exit 1; }
export PRETEND_AWS=$work/aws
mkdir -p "$work/bin" "$PRETEND_AWS"

# Answers like AWS. The files of $PRETEND_AWS change its answers.
cat > "$work/bin/aws" <<'STUB'
#!/usr/bin/env bash
cd "$PRETEND_AWS"
echo "$*" >> calls
case "$1 $2" in
  "elasticbeanstalk wait") # each wait gives up before the end of a slow update
    left=$(cat slow 2> /dev/null || echo 0)
    [ "$left" = 0 ] || { echo $((left - 1)) > slow; exit 255; } ;;
  "elasticbeanstalk describe-environments")
    case "$*" in
      *VersionLabel,*) printf '%s\tGreen\tbalancer.example\n' "$(cat running 2> /dev/null || echo v2)" ;;
      *EndpointURL*) echo 203.0.113.10 ;;
      *) echo Ready ;;
    esac ;;
  "elasticbeanstalk describe-instances-health") # AWS leaves out an empty value, unless the query replaces it
    case "$*" in *"|| 'unknown'"*) cat instances ;; *) sed 's/unknown//g' instances ;; esac ;;
  "elasticbeanstalk describe-environment-health") # the first line that is left, and the last one stays
    [ -s colors ] || exit 254
    case "$*" in *Causes*) cat causes ;; *) head -n 1 colors; [ "$(wc -l < colors)" = 1 ] || sed -i 1d colors ;; esac ;;
  "elasticbeanstalk describe-application"*) echo exists ;;
  "sts get-caller-identity") echo 123 ;;
  "iam put-role-policy") while [ "$1" != --policy-document ]; do shift; done; echo "$2" > policy ;;
esac
STUB
cat > "$work/bin/curl" <<'STUB'
#!/usr/bin/env bash
url=${*: -1}
echo "$url" >> "$PRETEND_AWS/visited"
[ ! -e "$PRETEND_AWS/down" ] || [ "$url" != "$(cat "$PRETEND_AWS/down")" ] || exit 22
case "$url" in */health/api) cat "$PRETEND_AWS/health" ;; esac
STUB
chmod +x "$work/bin/"*
export PATH="$work/bin:$PATH" GITHUB_STEP_SUMMARY=$work/summary GITHUB_SHA=abc CHECK_SECONDS=0

new_case() {
  rm -f "$PRETEND_AWS"/*
  printf 'v2\tv2\n' > "$PRETEND_AWS/instances"
  echo '{"status":"UP"}' > "$PRETEND_AWS/health"
  echo Green > "$PRETEND_AWS/colors"
  touch "$PRETEND_AWS/visited"
}
deploy() { # deploy [VARIABLE=value...]
  env APPLICATION=live-auctions BEANSTALK_ENVIRONMENT=live-auctions-qa-ha BUCKET=versions ENV_TAG=qa LABEL=v2 "$@" \
    bash "$root/scripts/deploy-beanstalk.sh" "$work/v2.zip" > "$work/output" 2>&1
}
visits() { [ "$(sort -u "$PRETEND_AWS/visited" | xargs)" = "$1" ] || fail "It must check $1, not $(xargs < "$PRETEND_AWS/visited")"; }

new_case
deploy || fail "The deployment failed: $(cat "$work/output")"
grep -q "update-environment --environment-name live-auctions-qa-ha --version-label v2" "$PRETEND_AWS/calls" \
  || fail "It must update the environment that it receives"
visits "http://balancer.example/api/auctions http://balancer.example/health"
echo "Without new addresses it checks the environment itself: ok"

new_case
deploy APP_DOMAIN=qa.example || fail "The deployment with a domain failed"
visits "https://qa.example/api/auctions https://qa.example/health/api"
new_case
deploy APP_DOMAIN=qa.example API_GATEWAY_URL=https://gateway.example/ || fail "The deployment with a gateway failed"
visits "https://gateway.example/api/auctions https://qa.example/health/api"
grep -q "https://qa.example" "$work/summary" || fail "The summary must have the domain"
echo "With a domain and a gateway it checks them: ok"

new_case
echo 2 > "$PRETEND_AWS/slow"
deploy || fail "It must wait for two servers, one after the other"
new_case
echo 9 > "$PRETEND_AWS/slow"
if deploy; then fail "It must not wait forever"; fi
echo "Waits for a slow update: ok"

new_case
echo v1 > "$PRETEND_AWS/running"
if deploy; then fail "A version that Beanstalk undid must fail"; fi
new_case
printf 'v2\tv1\n' > "$PRETEND_AWS/instances"
if deploy; then fail "One server with the old version must fail"; fi
new_case
printf 'v2\tunknown\n' > "$PRETEND_AWS/instances"
if deploy; then fail "One server that does not say its version must fail"; fi
new_case
printf 'unknown\tunknown\n' > "$PRETEND_AWS/instances"
deploy || fail "Without the versions of the servers it only warns"
grep -q "::warning::" "$work/output" || fail "It must warn that it does not know the versions"
new_case
echo '{"status":"DOWN"}' > "$PRETEND_AWS/health"
if deploy APP_DOMAIN=qa.example; then fail "An API without its database must fail"; fi
new_case
echo https://gateway.example/api/auctions > "$PRETEND_AWS/down"
if deploy APP_DOMAIN=qa.example API_GATEWAY_URL=https://gateway.example; then fail "A gateway that does not answer must fail"; fi
echo "Detects a deployment that did not work: ok"

# Only the console of AWS says why the health is not green, and not everybody can open it.
new_case
printf 'Yellow\nYellow\nGreen\n' > "$PRETEND_AWS/colors"
deploy || fail "A health that becomes green must pass"
if grep -q "::warning::" "$work/output"; then fail "It must not warn when the health becomes green"; fi
new_case
echo Yellow > "$PRETEND_AWS/colors"
printf 'The memory is almost full.\tOne server is slow.\n' > "$PRETEND_AWS/causes"
deploy || fail "A yellow health must only warn: the checks of the app passed"
for cause in "The memory is almost full." "One server is slow."; do
  grep -q "^::warning::.*Yellow.*$cause" "$work/output" || fail "It must say the cause: $cause"
  grep -q "Yellow.*$cause" "$work/summary" || fail "The summary must have the cause: $cause"
done
new_case
echo Yellow > "$PRETEND_AWS/colors"
echo None > "$PRETEND_AWS/causes"
deploy || fail "A yellow health without a cause must only warn"
grep -q "^::warning::.*Yellow.*gives no cause" "$work/output" || fail "It must say that AWS gives no cause"
new_case
rm "$PRETEND_AWS/colors"
deploy || fail "The deployment must not fail when AWS does not give the health"
echo "Says why the health is not green: ok"

# GitHub deploys with a role that may touch only the environments of its own stage.
for target in qa prod; do
  new_case
  bash "$root/infra/beanstalk/create-environment.sh" "$target" > /dev/null
  python3 - "$PRETEND_AWS/policy" "$target" <<'PY' || fail "The $target role must reach only its environments"
import json, sys
allowed = json.load(open(sys.argv[1]))["Statement"][0]["NotResource"]
current = {"qa": "live-auctions-api-qa", "prod": "live-auctions-prod"}[sys.argv[2]]
arn = "arn:aws:elasticbeanstalk:us-east-1:123:environment/live-auctions/"
sys.exit(allowed != [arn + current, arn + f"live-auctions-{sys.argv[2]}-ha"])
PY
done
echo "The role reaches the new environment of its stage, and no other: ok"
