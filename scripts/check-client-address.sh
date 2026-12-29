#!/usr/bin/env bash
# Checks which address the API gets for a visitor behind Cloudflare or CloudFront (GPW-226).
#
#   bash scripts/check-client-address.sh live-auctions-web:ci
#
# The sign-in limit counts failures per address, and the API takes the last one of X-Forwarded-For.
# The check starts the web image, a fake API that answers with that header, and requests from three
# networks: one with addresses of Cloudflare, one of CloudFront and one of nobody we trust. The
# networks exist only on this machine. Needs Docker; it removes what it creates.
set -euo pipefail

image=${1:?Usage: bash scripts/check-client-address.sh <web image>}
id=client-address-$$
work=$(mktemp -d)
cleanup() {
  docker rm -f "$id-web" "$id-api" > /dev/null 2>&1 || true
  docker network rm "$id-inside" "$id-cloudflare" "$id-cloudfront" "$id-other" > /dev/null 2>&1 || true
  rm -rf "$work"
}
trap cleanup EXIT

echo 'server { listen 8080; location / { return 200 "$http_x_forwarded_for"; } }' > "$work/default.conf"
chmod -R a+rX "$work"
docker network create "$id-inside" > /dev/null
docker network create --subnet 131.0.72.0/29 "$id-cloudflare" > /dev/null
docker network create --subnet 130.176.88.0/29 "$id-cloudfront" > /dev/null
docker network create --subnet 198.51.100.0/29 "$id-other" > /dev/null
docker run -d --name "$id-api" --network "$id-inside" --network-alias api \
  -v "$work/default.conf:/etc/nginx/conf.d/default.conf:ro" "$image" > /dev/null
docker run -d --name "$id-web" --network "$id-inside" "$image" > /dev/null
for network in cloudflare cloudfront other; do
  docker network connect --alias web "$id-$network" "$id-web"
done

# Sends a request from a server of that network and prints the address the API would count.
# Arguments: network, address of the server, X-Forwarded-For it sends.
counted() {
  docker run --rm --network "$id-$1" --ip "$2" --entrypoint wget "$image" \
    -qO- -T 5 --header "X-Forwarded-For: $3" http://web:8080/api/auctions | sed 's/.*, *//'
}

for _ in $(seq 1 20); do
  if [ -n "$(counted other 198.51.100.5 192.0.2.1 2> /dev/null)" ]; then break; fi
  sleep 1
done

failed=0
check() {
  local answer
  answer=$(counted "$3" "$4" "$5" || true)
  if [ "$answer" = "$2" ]; then
    echo "$1: ok"
  else
    echo "$1: expected $2, got '${answer:-no answer}'" >&2
    failed=1
  fi
}

#     what                                       expected       network    server         X-Forwarded-For
check "Visitor behind Cloudflare"                203.0.113.7    cloudflare 131.0.72.5     "203.0.113.7"
check "Another visitor, same Cloudflare server"  203.0.113.8    cloudflare 131.0.72.5     "203.0.113.8"
check "False address sent through Cloudflare"    203.0.113.7    cloudflare 131.0.72.5     "192.0.2.66, 203.0.113.7"
# A visitor of Cloudflare WARP has an address of Cloudflare, and must not choose another one.
check "Visitor with an address of Cloudflare"    104.28.0.9     cloudflare 131.0.72.5     "192.0.2.66, 104.28.0.9"
check "Visitor with IPv6 behind Cloudflare"      2001:db8::7    cloudflare 131.0.72.5     "2001:db8::7"
check "Visitor behind CloudFront"                203.0.113.7    cloudfront 130.176.88.5   "203.0.113.7"
check "False address sent straight to the server" 198.51.100.5  other      198.51.100.5   "192.0.2.66"
exit "$failed"
