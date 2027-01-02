#!/usr/bin/env bash
# Runs infra/beanstalk/close-load-balancer.sh (GPW-147) against a pretend AWS. It needs no account and
# changes nothing:
#
#   bash scripts/check-close-load-balancer.sh
#
# It does not prove that AWS accepts each option: the first run with the real account does.
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
script=$root/infra/beanstalk/close-load-balancer.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "::error::$1"; exit 1; }

mkdir -p "$work/bin" "$work/aws"
cat > "$work/bin/curl" <<'STUB'
#!/usr/bin/env bash
state=$PRETEND_AWS
case "$*" in
  *raw.githubusercontent.com*) cat "$state/ranges" ;;
  *execute-api*) if [ -e "$state/gateway-broken" ] && [ -e "$state/closed" ]; then printf 503; else printf 200; fi ;;
  *balancer.example.test*) if [ -e "$state/closed" ]; then printf 000; exit 28; else printf 200; fi ;;
  *grupo2qa*) if [ -e "$state/closed" ]; then cat "$state/domain-closed"; else cat "$state/domain"; fi ;;
  *) echo "Unexpected: curl $*" >&2; exit 1 ;;
esac
STUB
cat > "$work/bin/aws" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
state=$PRETEND_AWS
echo "$*" >> "$state/calls"
case "$1 $2" in
  "elasticbeanstalk describe-environment-resources") echo arn:balancer ;;
  "elasticbeanstalk describe-configuration-settings") if [ -e "$state/closed" ]; then echo sg-cloudflare; else echo None; fi ;;
  "elasticbeanstalk update-environment")
    # Like AWS: no change is accepted while another one is running.
    if [ -e "$state/updating" ] || [ -e "$state/rejects" ]; then echo "Must be Ready" >&2; exit 254; fi
    touch "$state/updating"
    case "$*" in *--options-to-remove*) rm -f "$state/closed" ;; *Value=sg-cloudflare*) touch "$state/closed" ;; esac ;;
  "elasticbeanstalk wait")
    if [ -e "$state/interrupt" ]; then rm "$state/interrupt"; kill -TERM "$PPID"; else rm -f "$state/updating"; fi ;;
  "elbv2 describe-load-balancers") case "$*" in *VpcId*) echo vpc-1 ;; *) echo balancer.example.test ;; esac ;;
  "apigatewayv2 get-apis") echo api1 ;;
  "ssm get-parameter") cat "$state/marker" ;;
  "ec2 describe-security-groups")
    case "$*" in
      *-ha-gateway*) echo sg-gateway ;;
      *-ha-cloudflare*) if [ -e "$state/group" ]; then echo sg-cloudflare; else echo None; fi ;;
    esac ;;
  "ec2 create-security-group") touch "$state/group"; echo sg-cloudflare ;;
  "ec2 describe-security-group-rules") cat "$state/rules" ;;
  "ec2 authorize-security-group-ingress")
    settings=${@: -1}
    python3 - "${settings#file://}" >> "$state/rules" <<'PY'
import json, sys
for entry in json.load(open(sys.argv[1])):
    assert entry["IpProtocol"] == "tcp" and entry["FromPort"] == entry["ToPort"]
    for source in [r["CidrIp"] for r in entry.get("IpRanges", [])] + [g["GroupId"] for g in entry.get("UserIdGroupPairs", [])]:
        print(f"sgr-{entry['FromPort']}-{source}", entry["FromPort"], source, sep="\t")
PY
    ;;
  "ec2 revoke-security-group-ingress")
    while [ "$1" != --security-group-rule-ids ]; do shift; done; shift
    for id in "$@"; do grep -vP "^\Q$id\E\t" "$state/rules" > "$state/left" || true; mv "$state/left" "$state/rules"; done ;;
  *) echo "Unexpected: aws $*" >&2; exit 1 ;;
esac
STUB
chmod +x "$work/bin/aws" "$work/bin/curl"
export PATH="$work/bin:$PATH" PRETEND_AWS=$work/aws WAIT_TRIES=2 WAIT_SECONDS=0
state=$PRETEND_AWS
cp "$root/apps/web/nginx/real-ip-ranges.conf" "$state/ranges"
up=$'HTTP/2 200\r\nServer: cloudflare\r\n\r\n{"status":"UP"}'
blocked=$'HTTP/2 403\r\nServer: cloudflare\r\n\r\nSorry, you have been blocked'
echo "$up" | tee "$state/domain" > "$state/domain-closed"
touch "$state/rules" "$state/calls"
changes() { grep -cE '^[a-z0-9]+ (create|authorize|revoke|update)-' "$state/calls" || true; }
stops_with() { # stops_with <text>
  if bash "$script" qa --apply > "$work/out" 2>&1; then fail "It must stop: $1"; fi
  grep -q "$1" "$work/out" || { cat "$work/out"; fail "It must say: $1"; }
}

echo live-auctions-api-qa > "$state/marker"
stops_with "still in live-auctions-api-qa"
echo live-auctions-qa-ha > "$state/marker"
printf 'HTTP/2 200\r\nServer: nginx\r\n\r\n{"status":"UP"}' > "$state/domain"
stops_with "does not go through Cloudflare"
echo "$up" > "$state/domain"
for bad in '# Cloudflare' '0.0.0.0/0' '10.0.0.0/8'; do
  if [ "$bad" = '# Cloudflare' ]; then echo "$bad" > "$state/ranges"
  else sed "s|173.245.48.0/20|$bad|" "$root/apps/web/nginx/real-ip-ranges.conf" > "$state/ranges"; fi
  stops_with "list of addresses"
done
cp "$root/apps/web/nginx/real-ip-ranges.conf" "$state/ranges"
bash "$script" qa > "$work/preview"
grep -q "anybody" "$work/preview" || fail "The preview must say that anybody can enter"
[ "$(changes)" = 0 ] || fail "Without --apply, or if something is wrong, nothing may change"
echo "Changes nothing without --apply or with a wrong list: ok"

touch "$state/gateway-broken"
stops_with "open again"
[ ! -e "$state/closed" ] || fail "If the gateway stops answering, it must open the load balancer again"
rm "$state/gateway-broken"
printf 'HTTP/2 522\r\nServer: cloudflare\r\n\r\n' > "$state/domain-closed"
stops_with "open again"
[ ! -e "$state/closed" ] || fail "If the domain stops answering, it must open the load balancer again"
echo "Opens it again when the domain or the gateway fail: ok"

echo "$up" > "$state/domain-closed"
touch "$state/interrupt"
if bash "$script" qa --apply > "$work/out" 2>&1; then fail "Interrupted, it must not say that it worked"; fi
[ ! -e "$state/closed" ] || fail "Interrupted while it closes, it must wait for AWS and open the load balancer again"
touch "$state/closed" "$state/updating"
bash "$script" qa --open > /dev/null
[ ! -e "$state/closed" ] || fail "--open must wait for the update that is running, and then open"
touch "$state/closed" "$state/rejects"
if bash "$script" qa --open > "$work/out" 2>&1; then fail "--open must fail when AWS rejects the change"; fi
rm "$state/closed" "$state/rejects"
echo "Opens it also during another update, and says so when it cannot: ok"

echo "$up" > "$state/domain-closed"
bash "$script" qa --apply > "$work/out" 2>&1 || { cat "$work/out"; fail "It failed"; }
[ -e "$state/closed" ] || fail "The load balancer must use the new group"
cloudflare=$(sed '/^# CloudFront/,$d' "$root/apps/web/nginx/real-ip-ranges.conf" | grep -oE '[0-9]+(\.[0-9]+){3}/[0-9]+')
expected=$({ for range in $cloudflare; do printf '80\t%s\n443\t%s\n' "$range" "$range"; done; printf '443\tsg-gateway\n'; } | sort)
diff <(cut -f2- "$state/rules" | sort) <(echo "$expected") || fail "Only Cloudflare (80 and 443) and the gateway (443) may enter"
[ "$(wc -l < "$state/rules")" -le 60 ] || fail "AWS allows 60 rules in a group"
echo "Only Cloudflare and the gateway can enter: ok"

before=$(changes)
bash "$script" qa --apply > /dev/null
[ "$(changes)" = "$before" ] || fail "A second run must change nothing"
sed -i 's|173.245.48.0/20|173.245.32.0/20|' "$state/ranges"
bash "$script" qa --apply > /dev/null
if grep -q '173.245.48.0' "$state/rules" || [ "$(grep -c '173.245.32.0' "$state/rules")" != 2 ]; then
  fail "A new list must add its ranges and remove the old ones"
fi
echo "Runs again, and follows the list: ok"

echo "$blocked" | tee "$state/domain" > "$state/domain-closed"
bash "$script" qa --apply > "$work/out"
grep -q "in your browser" "$work/out" || fail "If Cloudflare blocks CloudShell, it must ask for a check by hand"
bash "$script" qa --open > /dev/null
[ ! -e "$state/closed" ] || fail "--open must undo it"
if grep -E '^elasticbeanstalk update' "$state/calls" | grep -qv -e '--environment-name live-auctions-qa-ha '; then
  fail "No other environment may change"
fi
echo "Check by hand when Cloudflare blocks CloudShell, and the way back: ok"
