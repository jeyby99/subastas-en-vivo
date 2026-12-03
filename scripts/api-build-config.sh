#!/usr/bin/env bash
# Chooses the data source and the API address of one web build in CI (GPW-100, decision 3).
#
#   bash scripts/api-build-config.sh <QA|PROD> <web|app>
#
# Reads API_MODE and API_BASE_URL, which the workflow fills from the repository variables
# VITE_API_MODE_<QA|PROD> and VITE_API_BASE_URL_<QA|PROD> (docs/ci-cd/README.md#api-of-each-environment).
#
# - Unset or empty API_MODE: the build stays in mock mode, as before.
# - "web": the browser build, served by Nginx. It calls its own origin, so the API address is not
#   used and stays out of the build (and out of its Content-Security-Policy).
# - "app": the build inside the Android and desktop apps. In http mode it needs the API address.
#
# Writes VITE_API_MODE (and VITE_API_BASE_URL for an app) to $GITHUB_ENV for the next steps,
# `mode=<mock|http>` to $GITHUB_OUTPUT, and one line to the job summary.
set -euo pipefail

label="${1:?usage: api-build-config.sh <QA|PROD> <web|app>}"
target="${2:?usage: api-build-config.sh <QA|PROD> <web|app>}"
mode="${API_MODE:-mock}"
base_url="${API_BASE_URL:-}"

case "$mode" in
  mock | http) ;;
  *)
    echo "::error::VITE_API_MODE_$label is '$mode'. Use 'mock' or 'http', or leave it unset."
    exit 1
    ;;
esac

if [ "$target" = "web" ] || [ "$mode" = "mock" ]; then
  base_url=""
elif [ -z "$base_url" ]; then
  echo "::error::VITE_API_MODE_$label is 'http' but VITE_API_BASE_URL_$label is not set. The $label app would have no API to call."
  exit 1
elif ! [[ "$base_url" =~ ^https?://[^[:space:]]+$ ]]; then
  echo "::error::VITE_API_BASE_URL_$label must be an absolute http(s) URL with no spaces, for example https://abc123.execute-api.us-east-1.amazonaws.com."
  exit 1
elif [[ "$base_url" != https://* ]]; then
  echo "::warning::VITE_API_BASE_URL_$label is not HTTPS. The Android app (origin https://localhost) blocks mixed content, so it cannot call it."
fi

{
  echo "VITE_API_MODE=$mode"
  if [ -n "$base_url" ]; then echo "VITE_API_BASE_URL=$base_url"; fi
} >> "${GITHUB_ENV:-/dev/null}"
echo "mode=$mode" >> "${GITHUB_OUTPUT:-/dev/null}"

if [ "$mode" = "mock" ]; then
  line="$label $target build: mock data (VITE_API_MODE_$label is not 'http')."
elif [ "$target" = "web" ]; then
  line="$label $target build: http mode, calls its own origin (/api, /ws) through Nginx."
else
  line="$label $target build: http mode, API at \`$base_url\`."
fi
echo "$line"
echo "$line" >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
