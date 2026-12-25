#!/usr/bin/env bash
# Writes apps/web/nginx/real-ip-ranges.conf: the servers of Cloudflare and CloudFront, whose
# X-Forwarded-For Nginx trusts (GPW-226).
#
#   bash infra/nginx/update-real-ip-ranges.sh            # writes the file
#   bash infra/nginx/update-real-ip-ranges.sh --check    # fails if the published lists changed
#
# "Real IP ranges" (.github/workflows/real-ip-ranges.yml) runs the check on the first day of each month.
# Needs curl and Python 3. It reads only public lists.
set -euo pipefail

file="$(dirname "$0")/../../apps/web/nginx/real-ip-ranges.conf"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

get() { curl -fsS --retry 3 --max-time 30 "$1" -o "$work/$2"; }
get https://www.cloudflare.com/ips-v4 cloudflare-v4
get https://www.cloudflare.com/ips-v6 cloudflare-v6
get https://ip-ranges.amazonaws.com/ip-ranges.json aws.json

python=python3
python3 -c '' 2> /dev/null || python=python # Windows
"$python" - "$work" > "$work/new.conf" <<'PY'
import ipaddress, json, pathlib, sys

work = pathlib.Path(sys.argv[1])
sys.stdout.reconfigure(newline="\n")


def networks(name, values, at_least):
    found = {ipaddress.ip_network(value) for value in values}
    # A wrong or empty answer must not become the list: a wide range would let anybody choose an address.
    if len(found) < at_least:
        sys.exit(f"{name}: only {len(found)} ranges")
    for network in found:
        if not network.is_global or network.prefixlen < (8 if network.version == 4 else 24):
            sys.exit(f"{name}: unexpected range {network}")
    return sorted(found, key=lambda network: (network.version, network))


cloudflare = (work / "cloudflare-v4").read_text().split() + (work / "cloudflare-v6").read_text().split()
aws = json.loads((work / "aws.json").read_text())
cloudfront = [entry.get("ip_prefix") or entry["ipv6_prefix"]
              for entry in aws["prefixes"] + aws["ipv6_prefixes"]
              if entry["service"] == "CLOUDFRONT_ORIGIN_FACING"]

print("# Written by infra/nginx/update-real-ip-ranges.sh (GPW-226). Do not edit by hand.")
for name, values in (("Cloudflare", cloudflare), ("CloudFront", cloudfront)):
    print(f"# {name}")
    for network in networks(name, values, 10):
        print(f"set_real_ip_from {network};")
PY

if [ "${1:-}" = "--check" ]; then
  tr -d '\r' < "$file" | diff - "$work/new.conf" && echo "The ranges are up to date." && exit 0
  echo "The published ranges changed. Run: bash infra/nginx/update-real-ip-ranges.sh" >&2
  exit 1
fi
cp "$work/new.conf" "$file"
echo "$(grep -c set_real_ip_from "$file") ranges in $file"
