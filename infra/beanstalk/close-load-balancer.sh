#!/usr/bin/env bash
# Leaves the load balancer of QA or PROD open only for Cloudflare and for the API Gateway (GPW-147), so nobody
# skips the filters of Cloudflare. The account owner runs it in AWS CloudShell (us-east-1), when the domain
# already points to the environment with two instances and the release checklist has passed:
#
#   bash close-load-balancer.sh qa            # shows what would change; changes nothing
#   bash close-load-balancer.sh qa --apply    # closes it, and opens it again if something stops working
#   bash close-load-balancer.sh qa --open     # undoes --apply
#
# Run --apply again when the list of addresses of Cloudflare changes. Port 80 stays open for Cloudflare: it
# uses it for the visitors that write http://, and Nginx sends them to HTTPS. CloudFront needs no rule of its
# own, because it enters by the gateway and by the domain.
set -euo pipefail

TARGET=${1:-} MODE=${2:-}
case "$TARGET" in
  qa) DOMAIN=grupo2qa.programacionwebuce.net ;;
  prod) DOMAIN=grupo2prod.programacionwebuce.net ;;
  *) TARGET= ;;
esac
case "$MODE" in '' | --apply | --open) ;; *) TARGET= ;; esac
[ -n "$TARGET" ] || { echo "Usage: bash close-load-balancer.sh qa|prod [--apply|--open]" >&2; exit 2; }
export AWS_DEFAULT_REGION=us-east-1 AWS_PAGER=""

NAME=live-auctions-$TARGET-ha
RANGES=https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/apps/web/nginx/real-ip-ranges.conf
OPTIONS=aws:elbv2:loadbalancer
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
group_named() {
  find_one aws ec2 describe-security-groups --filters "Name=vpc-id,Values=$vpc" "Name=group-name,Values=$1" \
    --query 'SecurityGroups[0].GroupId'
}
status_of() { curl -s -o /dev/null -m 10 -w '%{http_code}' "$@" || true; }
ready() {
  local try
  for try in 1 2 3; do # each wait gives up after about 7 minutes
    if aws elasticbeanstalk wait environment-updated --environment-names "$NAME"; then return 0; fi
  done
  return 1
}
update() { # update <options>: a change of the load balancer, not of the servers
  # "|| return 1" is needed: Bash ignores "set -e" in a function called with ||.
  aws elasticbeanstalk update-environment --environment-name "$NAME" "$@" > /dev/null || return 1
  ready
}
open_again() {
  echo "Opening the load balancer (some minutes). Do not close this window"
  ready || return 1 # AWS rejects a change while another one is running
  update --options-to-remove "Namespace=$OPTIONS,OptionName=SecurityGroups" \
    "Namespace=$OPTIONS,OptionName=ManagedSecurityGroup"
}

balancer=$(find_one aws elasticbeanstalk describe-environment-resources --environment-name "$NAME" \
  --query 'EnvironmentResources.LoadBalancers[0].Name')
[ -n "$balancer" ] || stop "The environment $NAME has no load balancer. Run create-ha-environment.sh $TARGET first"
if [ "$MODE" = --open ]; then
  open_again || stop "It was not opened. Look at the events of $NAME in the console, and run it again"
  echo "Done: anybody can enter the load balancer of $NAME again"
  exit 0
fi

address=$(aws elbv2 describe-load-balancers --load-balancer-arns "$balancer" \
  --query 'LoadBalancers[0].DNSName' --output text)
vpc=$(aws elbv2 describe-load-balancers --load-balancer-arns "$balancer" \
  --query 'LoadBalancers[0].VpcId' --output text)
api=$(find_one aws apigatewayv2 get-apis --query "Items[?Name=='$NAME'] | [0].ApiId")
gateway=https://$api.execute-api.us-east-1.amazonaws.com/$TARGET/api/auctions

# up: it answers. blocked: Cloudflare does not let this computer in, so it proves nothing. down: anything else.
domain_state() {
  local answer
  answer=$(curl -sS -m 15 -D - "https://$DOMAIN/health/api" 2>&1) || true
  if ! grep -qi '^server: cloudflare' <<< "$answer"; then echo "outside Cloudflare"
  elif grep -q '"status":"UP"' <<< "$answer"; then echo up
  elif grep -qE '^HTTP/[0-9.]+ 403' <<< "$answer"; then echo blocked
  else echo down; fi
}
works() { # the domain and the gateway, some seconds after a change
  local try
  for ((try = 0; try < ${WAIT_TRIES:-10}; try++)); do
    domain=$(domain_state)
    if [[ "$domain" =~ ^(up|blocked)$ ]] && { [ -z "$api" ] || [ "$(status_of "$gateway")" = 200 ]; }; then return 0; fi
    sleep "${WAIT_SECONDS:-6}"
  done
  return 1
}
nobody_enters() { [ "$(status_of "http://$address/")$(status_of -k "https://$address/")" = 000000 ]; }

echo "What it needs"
marker=$(find_one aws ssm get-parameter --name "/live-auctions/$TARGET/current-environment" --query Parameter.Value)
[ "$marker" = "$NAME" ] || stop "  The good data is still in ${marker:-the old environment}. First: move-data.sh, with --final"
if ! works; then
  [ "$domain" != "outside Cloudflare" ] || stop "  https://$DOMAIN does not go through Cloudflare"
  stop "  The domain or the gateway do not work now (domain: $domain). Nothing was changed"
fi
curl -fsS --retry 3 -m 30 "$RANGES" > "$work/ranges"
# A wrong or empty list would close the web for everybody, or open it to anybody.
python3 - "$work/ranges" > "$work/cloudflare" <<'PY' || stop "  The list of addresses of Cloudflare is not valid"
import ipaddress, re, sys

section = open(sys.argv[1]).read().split("# Cloudflare\n", 1)[-1].split("# CloudFront", 1)[0]
found = [ipaddress.ip_network(value) for value in re.findall(r"set_real_ip_from (\S+);", section)]
# The load balancer has no IPv6 address, and AWS allows 60 rules in a group: two for each range, and the gateway.
ranges = [network for network in found if network.version == 4]
if not 10 <= len(ranges) <= 29 or any(not network.is_global or network.prefixlen < 8 for network in ranges):
    sys.exit(1)
print(*ranges, sep="\n")
PY
echo "  ok: the domain goes through Cloudflare, which has $(wc -l < "$work/cloudflare") ranges"

entry=$(group_named "$NAME-gateway")
[ -z "$api" ] || [ -n "$entry" ] || stop "  The gateway has no security group: run create-gateway.sh $TARGET --apply again"
{
  while read -r range; do printf '80\t%s\n443\t%s\n' "$range" "$range"; done < "$work/cloudflare"
  [ -z "$entry" ] || printf '443\t%s\n' "$entry"
} | sort > "$work/wanted"

group=$(group_named "$NAME-cloudflare")
used=$(find_one aws elasticbeanstalk describe-configuration-settings --application-name live-auctions \
  --environment-name "$NAME" --query \
  "ConfigurationSettings[0].OptionSettings[?Namespace=='$OPTIONS' && OptionName=='ManagedSecurityGroup'].Value | [0]")
closed=
[ -z "$group" ] || [ "$used" != "$group" ] || closed=yes
echo "Who can enter the load balancer: $([ -n "$closed" ] && echo "Cloudflare and the gateway" || echo anybody)"
if [ "$MODE" != --apply ]; then
  echo "Nothing was changed. To let in only Cloudflare and the gateway: bash close-load-balancer.sh $TARGET --apply"
  exit 0
fi

if [ -z "$group" ]; then
  group=$(aws ec2 create-security-group --vpc-id "$vpc" --group-name "$NAME-cloudflare" \
    --description "From Cloudflare and API Gateway to the load balancer of $TARGET (GPW-147)" \
    --tag-specifications "ResourceType=security-group,Tags=[{Key=project,Value=live-auctions},{Key=env,Value=$TARGET}]" \
    --query GroupId --output text)
fi
aws ec2 describe-security-group-rules --filters "Name=group-id,Values=$group" --query \
  'SecurityGroupRules[?!IsEgress].[SecurityGroupRuleId, FromPort, CidrIpv4 || ReferencedGroupInfo.GroupId]' \
  --output text | sort -k2 > "$work/rules"
cut -f2- "$work/rules" | sort > "$work/present"
comm -23 "$work/wanted" "$work/present" > "$work/new"
if [ -s "$work/new" ]; then
  python3 - "$work/new" > "$work/permissions.json" <<'PY'
import json, sys

permissions = {}
for line in open(sys.argv[1]):
    port, source = line.split()
    entry = permissions.setdefault(port, {"IpProtocol": "tcp", "FromPort": int(port), "ToPort": int(port)})
    if source.startswith("sg-"):
        entry.setdefault("UserIdGroupPairs", []).append({"GroupId": source, "Description": "API Gateway"})
    else:
        entry.setdefault("IpRanges", []).append({"CidrIp": source, "Description": "Cloudflare"})
print(json.dumps(list(permissions.values())))
PY
  aws ec2 authorize-security-group-ingress --group-id "$group" --ip-permissions "file://$work/permissions.json" > /dev/null
  echo "  added: $(wc -l < "$work/new") rules"
fi
# After adding the new ones: a range that changed is never missing.
mapfile -t old < <(awk -F '\t' 'NR == FNR { wanted[$0]; next } !(($2 "\t" $3) in wanted) { print $1 }' \
  "$work/wanted" "$work/rules")
if [ "${#old[@]}" -gt 0 ]; then
  aws ec2 revoke-security-group-ingress --group-id "$group" --security-group-rule-ids "${old[@]}" > /dev/null
  echo "  removed: ${#old[@]} old rules"
fi

if [ -z "$closed" ]; then
  echo "Changing the load balancer (some minutes)"
  # From here, anything that is not a confirmed close opens it again, also Ctrl+C.
  trap 'trap "" HUP INT TERM; open_again || echo "WARNING: the web may be closed. Run it with --open" >&2; rm -rf "$work"' EXIT
  trap 'exit 130' HUP INT TERM
  update --option-settings "Namespace=$OPTIONS,OptionName=SecurityGroups,Value=$group" \
    "Namespace=$OPTIONS,OptionName=ManagedSecurityGroup,Value=$group" \
    || stop "$NAME did not finish its update, so the load balancer is open again"
fi
if ! works || ! nobody_enters; then
  [ -z "$closed" ] || stop "Something does not work (domain: $domain). To open the load balancer: --open"
  stop "It did not work (domain: $domain), so the load balancer is open again"
fi
trap 'rm -rf "$work"' EXIT
echo "Done: only Cloudflare and the gateway can enter the load balancer of $NAME"
if [ "$domain" = blocked ]; then
  echo "Cloudflare does not let CloudShell in. Open https://$DOMAIN in your browser NOW. If it fails: --open"
fi
