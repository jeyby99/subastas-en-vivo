#!/usr/bin/env bash
# Checks the Keycloak of compose.yaml (GPW-146): the rest of the stack does not need it, a missing password
# stops only Keycloak, and the test account signs in as a browser does. It needs Docker, and it uses its own
# project name, port and random passwords, so it does not touch the stack that you are running:
#
#   bash infra/keycloak/check.sh
set -euo pipefail
cd "$(dirname "$0")/../.."

export KEYCLOAK_PORT=${KEYCLOAK_CHECK_PORT:-18180}
unset KEYCLOAK_ADMIN_PASSWORD KEYCLOAK_STAFF_PASSWORD
compose() { docker compose --env-file /dev/null -p keycloak-check "$@"; }
trap 'compose --profile staff down -v > /dev/null 2>&1 || true' EXIT
fail() { echo "::error::$1"; compose --profile staff logs keycloak 2> /dev/null | tail -n 30 || true; exit 1; }

services=$(compose config --services) || fail "Without .env the stack must work as before"
if grep -qx keycloak <<< "$services"; then fail "Keycloak must start only with the profile staff"; fi
issuer=$(compose config --format json | python3 -Ic 'import json, sys; print(json.load(sys.stdin)["services"]["api"]["environment"]["APP_STAFF_ISSUER"])')
[ -z "$issuer" ] || fail "Without .env the staff routes of the API must stay off"
echo "The rest of the stack needs no .env: ok"

for missing in KEYCLOAK_ADMIN_PASSWORD KEYCLOAK_STAFF_PASSWORD; do
  other=KEYCLOAK_STAFF_PASSWORD
  [ "$missing" = KEYCLOAK_ADMIN_PASSWORD ] || other=KEYCLOAK_ADMIN_PASSWORD
  if output=$(env "$other=x" docker compose --env-file /dev/null -p keycloak-check --profile staff \
      run --rm --no-deps -T keycloak 2>&1); then fail "Without $missing Keycloak must not start"; fi
  grep -q "$missing is missing. Write it in the .env file" <<< "$output" || fail "It must say that $missing is missing: $output"
done
echo "Says which password is missing: ok"

KEYCLOAK_ADMIN_PASSWORD=$(openssl rand -hex 16) KEYCLOAK_STAFF_PASSWORD=$(openssl rand -hex 16)
export KEYCLOAK_ADMIN_PASSWORD KEYCLOAK_STAFF_PASSWORD
compose --profile staff up --wait --wait-timeout 180 keycloak > /dev/null 2>&1 || fail "Keycloak did not start"
echo "Starts with the realm: ok"

python3 -I infra/keycloak/check_sign_in.py "http://localhost:$KEYCLOAK_PORT" || fail "The sign-in is not the expected one"
