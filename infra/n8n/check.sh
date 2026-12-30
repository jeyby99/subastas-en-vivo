#!/usr/bin/env bash
# Checks n8n and Mailpit of compose.yaml (GPW-154): the rest of the stack does not need them, n8n says when
# its token is missing, and the workflow sends the right e-mails, once. It needs Docker and Python 3, and it
# uses its own project name, ports and random token, so it does not touch the stack that you are running:
#
#   bash infra/n8n/check.sh
set -euo pipefail
cd "$(dirname "$0")/../.."

export N8N_PORT=${N8N_CHECK_PORT:-15678} MAILPIT_PORT=${MAILPIT_CHECK_PORT:-18025}
unset APP_N8N_WEBHOOK_URL APP_N8N_WEBHOOK_TOKEN COMPOSE_PROFILES
# On Windows, python3 can be only a link to the Microsoft Store.
python=python3
"$python" -c '' 2> /dev/null || python=python
compose() { docker compose --env-file /dev/null -p n8n-check "$@"; }
trap 'compose --profile automation down -v > /dev/null 2>&1 || true' EXIT
fail() { echo "::error::$1"; compose --profile automation logs n8n 2> /dev/null | tail -n 30 || true; exit 1; }
check() { "$python" -I infra/n8n/check.py "$@" || fail "The e-mails are not the expected ones"; }

check file

services=$(compose config --services) || fail "Without .env the stack must work as before"
if grep -qxE 'n8n|mailpit' <<< "$services"; then fail "n8n must start only with the profile automation"; fi
url=$(compose config --format json | "$python" -Ic 'import json, sys; print(json.load(sys.stdin)["services"]["api"]["environment"]["APP_N8N_WEBHOOK_URL"])')
[ -z "$url" ] || fail "Without .env the API must call nobody"
echo "The rest of the stack needs no .env: ok"

if output=$(compose run --rm --no-deps -T n8n 2>&1); then fail "Without its token n8n must not start"; fi
grep -q "APP_N8N_WEBHOOK_TOKEN is missing. Write it in the .env file" <<< "$output" || fail "It must say what is missing: $output"
echo "Says that the token is missing: ok"

APP_N8N_WEBHOOK_TOKEN=$(openssl rand -hex 16)
export APP_N8N_WEBHOOK_TOKEN
compose up --wait --wait-timeout 240 n8n > /dev/null 2>&1 || fail "n8n did not start"
echo "Starts with the workflow, and Mailpit with it: ok"

check e-mails
compose stop mailpit > /dev/null 2>&1
check mail-server-stopped
compose start --wait mailpit > /dev/null 2>&1 || fail "Mailpit did not start again"
compose restart n8n > /dev/null 2>&1
compose up --wait --wait-timeout 240 n8n > /dev/null 2>&1 || fail "n8n did not start again"
check after-a-restart
