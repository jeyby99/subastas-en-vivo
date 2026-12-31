#!/usr/bin/env bash
# Chooses the data source and the API address of one web build in CI (GPW-100, decision 3).
#
#   bash scripts/api-build-config.sh <QA|PROD> <web|app>
#
# Reads API_MODE and API_BASE_URL, which the workflow fills from the repository variables
# VITE_API_MODE_<QA|PROD> and VITE_API_BASE_URL_<QA|PROD> (docs/ci-cd/README.md#api-of-each-environment),
# and DEPLOY_BUILD ("true" only on a push to test or main; unset counts as "true").
#
# - Unset or empty API_MODE: the build stays in mock mode, as before.
# - Not a deployment build (pull requests and dev): mock mode, so the E2E tests, which run the web
#   image without an API, still find the sample data.
# - "web": the browser build. It calls /api on WEB_API_BASE_URL, the API Gateway of its environment, or on
#   its own origin when that is empty (GPW-205). The build for S3 never sets it: CloudFront sends /api there.
# - "app": the build inside the Android and desktop apps. In http mode it needs the API address;
#   without one it keeps the sample data and the job shows a warning. WS_BASE_URL is the address of /ws
#   when the API one is a gateway, which does not carry WebSockets (GPW-205).
#
# WEB_API_BASE_URL and WS_BASE_URL come from VITE_WEB_API_BASE_URL_<QA|PROD> and VITE_WS_BASE_URL_<QA|PROD>.
#
# Error monitoring (GPW-142): SENTRY_DSN comes from VITE_SENTRY_DSN_<QA|PROD>. Only deployment builds
# get it, so pull requests, dev and their E2E runs never send events to Sentry. It must be a sentry.io
# DSN: the Content-Security-Policy allows only https://*.sentry.io.
#
# Writes VITE_API_MODE and the addresses of that build to $GITHUB_ENV for the next steps, plus
# VITE_SENTRY_DSN and VITE_RELEASE (the commit) when monitoring is on; `mode=<mock|http>`,
# `web_api_base_url=<URL or empty>` and `sentry_dsn=<DSN or empty>` to $GITHUB_OUTPUT, and one line to the job summary.
set -euo pipefail

label="${1:?usage: api-build-config.sh <QA|PROD> <web|app>}"
target="${2:?usage: api-build-config.sh <QA|PROD> <web|app>}"
mode="${API_MODE:-mock}"
base_url="${API_BASE_URL:-}"
web_base_url="${WEB_API_BASE_URL:-}"
ws_base_url="${WS_BASE_URL:-}"
sentry_dsn="${SENTRY_DSN:-}"
deploy_build="${DEPLOY_BUILD:-true}"
reason="VITE_API_MODE_$label is not 'http'"

case "$mode" in
  mock | http) ;;
  *)
    echo "::error::VITE_API_MODE_$label is '$mode'. Use 'mock' or 'http', or leave it unset."
    exit 1
    ;;
esac

if [ "$mode" = "http" ] && [ "$deploy_build" != "true" ]; then
  mode="mock"
  reason="not a deployment build: pull requests and dev keep the sample data for the E2E tests"
fi

# GPW-205: a wrong address breaks every call of the page, so the build stops here. Both must be HTTPS,
# because the pages that call them are.
check_https() {
  if [ -n "$2" ] && ! [[ "$2" =~ ^https://[^[:space:]]+$ ]]; then
    echo "::error::$1_$label must be an https:// URL with no spaces, for example $3."
    exit 1
  fi
}
check_https VITE_WEB_API_BASE_URL "$web_base_url" https://abc123.execute-api.us-east-1.amazonaws.com/qa
check_https VITE_WS_BASE_URL "$ws_base_url" https://grupo2qa.programacionwebuce.net

if [ "$target" = "web" ] || [ "$mode" = "mock" ]; then
  base_url=""
elif [ -z "$base_url" ]; then
  echo "::warning::VITE_API_MODE_$label is 'http' but VITE_API_BASE_URL_$label is not set, so the $label app keeps the sample data. Set it to the HTTPS address of the $label API (QA: https://grupo2qa.programacionwebuce.net, GPW-202)."
  mode="mock"
  reason="VITE_API_BASE_URL_$label is not set"
elif ! [[ "$base_url" =~ ^https?://[^[:space:]]+$ ]]; then
  echo "::error::VITE_API_BASE_URL_$label must be an absolute http(s) URL with no spaces, for example https://grupo2qa.programacionwebuce.net."
  exit 1
elif [[ "$base_url" != https://* ]]; then
  echo "::warning::VITE_API_BASE_URL_$label is not HTTPS. The Android app (origin https://localhost) blocks mixed content, so it cannot call it."
fi

# After the mode is final: each build gets only the addresses it uses.
if [ "$target" != "web" ] || [ "$mode" = "mock" ]; then web_base_url=""; fi
if [ "$target" != "app" ] || [ "$mode" = "mock" ]; then ws_base_url=""; fi
if [ -z "$ws_base_url" ] && [[ "$base_url" == *.execute-api.* ]]; then
  echo "::warning::VITE_API_BASE_URL_$label is an API Gateway, which does not carry WebSockets, and VITE_WS_BASE_URL_$label is not set: the $label app will not show live prices (GPW-205)."
fi

if [ "$deploy_build" != "true" ]; then
  sentry_dsn=""
elif [ -n "$sentry_dsn" ] && ! [[ "$sentry_dsn" =~ ^https://[^@/[:space:]]+@[^/[:space:]]+\.sentry\.io/[0-9]+$ ]]; then
  echo "::error::VITE_SENTRY_DSN_$label must be the DSN of a sentry.io project, like https://<key>@o123.ingest.us.sentry.io/456. The Content-Security-Policy allows no other host."
  exit 1
fi

{
  echo "VITE_API_MODE=$mode"
  if [ -n "$base_url" ]; then echo "VITE_API_BASE_URL=$base_url"; fi
  if [ -n "$web_base_url" ]; then echo "VITE_WEB_API_BASE_URL=$web_base_url"; fi
  if [ -n "$ws_base_url" ]; then echo "VITE_WS_BASE_URL=$ws_base_url"; fi
  if [ -n "$sentry_dsn" ]; then
    echo "VITE_SENTRY_DSN=$sentry_dsn"
    echo "VITE_RELEASE=${GITHUB_SHA:-}"
  fi
} >> "${GITHUB_ENV:-/dev/null}"
{
  echo "mode=$mode"
  echo "web_api_base_url=$web_base_url"
  echo "sentry_dsn=$sentry_dsn"
} >> "${GITHUB_OUTPUT:-/dev/null}"

if [ "$mode" = "mock" ]; then
  line="$label $target build: mock data ($reason)."
elif [ -n "$web_base_url" ]; then
  line="$label $target build: http mode, API at \`$web_base_url\`, /ws on its own origin."
elif [ "$target" = "web" ]; then
  line="$label $target build: http mode, calls its own origin (/api, /ws)."
else
  line="$label $target build: http mode, API at \`$base_url\`, /ws at \`${ws_base_url:-$base_url}\`."
fi
if [ -n "$sentry_dsn" ]; then
  line="$line Errors go to Sentry."
else
  line="$line Sentry off."
fi
echo "$line"
echo "$line" >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
