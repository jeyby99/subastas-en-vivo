#!/usr/bin/env bash
# Checks the Elastic Beanstalk bundle (infra/beanstalk/docker-compose.yml) without starting it (GPW-170).
#
#   bash scripts/check-beanstalk-bundle.sh
#
# The same bundle runs QA and PROD, and each environment gives it only the environment properties it
# has. So the bundle must be safe with nothing set:
#
# 1. No property set (as in PROD): the file is valid, Swagger UI is off, Stripe and Sentry are empty.
# 2. Dummy values set (as in QA after GPW-171): each one reaches the api container, and no other.
# 3. COMPOSE_PROFILES=local-db (GPW-200): the db container runs and the API uses it, as before profiles.
# 4. SPRING_DATASOURCE_URL without that profile: no db container, and the API uses the given database.
#
# Needs Docker Compose and Node.js; it never contacts Docker Hub or AWS. The dummy values are not secrets.
set -euo pipefail

bundle="$(dirname "$0")/../infra/beanstalk/docker-compose.yml"
names=(APP_VALKEY_URL APP_READ_DATASOURCE_URL APP_GATEWAY_SECRET APP_DOCS_ENABLED APP_DOCS_USER APP_DOCS_PASSWORD STRIPE_SECRET_KEY STRIPE_WEBHOOK_SECRET
  STRIPE_PUBLISHABLE_KEY SENTRY_DSN SENTRY_ENVIRONMENT APP_MONITORING_STARTUP_CHECK APP_SOAP_ADDRESS
  APP_RATE_LIMIT_ENABLED APP_RATE_LIMIT_WRITES_PER_HOST APP_RATE_LIMIT_BIDS_PER_USER APP_RATE_LIMIT_READS_PER_HOST)
# The properties every environment already has; their values do not matter here.
base=(POSTGRES_DB=check POSTGRES_USER=check POSTGRES_PASSWORD=check APP_JWT_SECRET=check
  APP_CORS_ALLOWED_ORIGINS=http://check)

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$bundle" "$work/docker-compose.yml"

render() {
  # Beanstalk writes the properties in a .env file next to the bundle, so the check does the same.
  printf '%s\n' "${base[@]}" "$@" > "$work/.env"
  # A value from the calling shell would win over that file and hide a missing default.
  local unset_args=()
  for name in "${names[@]}" "${base[@]%%=*}" COMPOSE_PROFILES SPRING_DATASOURCE_URL; do unset_args+=(-u "$name"); done
  env "${unset_args[@]}" docker compose -f "$work/docker-compose.yml" config --format json
}

# Compares the environment of each service with the expected values. Prints one line per mismatch.
check() {
  local label="$1" expected="$2"
  EXPECTED="$expected" LABEL="$label" node -e '
    const config = JSON.parse(require("fs").readFileSync(0, "utf8"));
    const expected = JSON.parse(process.env.EXPECTED);
    const names = Object.keys(expected);
    let failed = 0;
    for (const [service, definition] of Object.entries(config.services)) {
      const env = definition.environment || {};
      for (const name of names) {
        if (service === "api") {
          const value = env[name] ?? "<missing>";
          if (value !== expected[name]) {
            console.log(`::error::${process.env.LABEL}: api ${name} is "${value}", expected "${expected[name]}"`);
            failed++;
          }
        } else if (name in env) {
          console.log(`::error::${process.env.LABEL}: ${name} must reach only the api container, not ${service}`);
          failed++;
        }
      }
    }
    if (failed) process.exit(1);
    console.log(`${process.env.LABEL}: ok`);
  '
}

render | check "No property set (PROD)" '{
  "APP_VALKEY_URL": "", "APP_READ_DATASOURCE_URL": "", "APP_GATEWAY_SECRET": "",
  "APP_DOCS_ENABLED": "false", "APP_DOCS_USER": "", "APP_DOCS_PASSWORD": "",
  "STRIPE_SECRET_KEY": "", "STRIPE_WEBHOOK_SECRET": "", "STRIPE_PUBLISHABLE_KEY": "",
  "SENTRY_DSN": "", "SENTRY_ENVIRONMENT": "qa", "APP_MONITORING_STARTUP_CHECK": "false", "APP_SOAP_ADDRESS": "",
  "APP_RATE_LIMIT_ENABLED": "true", "APP_RATE_LIMIT_WRITES_PER_HOST": "10",
  "APP_RATE_LIMIT_BIDS_PER_USER": "10", "APP_RATE_LIMIT_READS_PER_HOST": "100"
}'

render APP_VALKEY_URL=dummy-valkey APP_READ_DATASOURCE_URL=dummy-replica APP_GATEWAY_SECRET=dummy-gateway \
  APP_DOCS_ENABLED=true APP_DOCS_USER=dummy-user APP_DOCS_PASSWORD=dummy-password \
  STRIPE_SECRET_KEY=dummy-key STRIPE_WEBHOOK_SECRET=dummy-webhook STRIPE_PUBLISHABLE_KEY=dummy-public \
  SENTRY_DSN=dummy-dsn SENTRY_ENVIRONMENT=dummy-env APP_MONITORING_STARTUP_CHECK=true APP_SOAP_ADDRESS=dummy-address \
  APP_RATE_LIMIT_ENABLED=false APP_RATE_LIMIT_WRITES_PER_HOST=300 APP_RATE_LIMIT_BIDS_PER_USER=20 \
  APP_RATE_LIMIT_READS_PER_HOST=3000 \
  | check "Every property set (QA)" '{
  "APP_VALKEY_URL": "dummy-valkey", "APP_READ_DATASOURCE_URL": "dummy-replica", "APP_GATEWAY_SECRET": "dummy-gateway",
  "APP_DOCS_ENABLED": "true", "APP_DOCS_USER": "dummy-user", "APP_DOCS_PASSWORD": "dummy-password",
  "STRIPE_SECRET_KEY": "dummy-key", "STRIPE_WEBHOOK_SECRET": "dummy-webhook",
  "STRIPE_PUBLISHABLE_KEY": "dummy-public",
  "SENTRY_DSN": "dummy-dsn", "SENTRY_ENVIRONMENT": "dummy-env", "APP_MONITORING_STARTUP_CHECK": "true",
  "APP_SOAP_ADDRESS": "dummy-address",
  "APP_RATE_LIMIT_ENABLED": "false", "APP_RATE_LIMIT_WRITES_PER_HOST": "300",
  "APP_RATE_LIMIT_BIDS_PER_USER": "20", "APP_RATE_LIMIT_READS_PER_HOST": "3000"
}'

# Compares the services that run and the database address of the API with the expected ones.
check_database() {
  LABEL="$1" SERVICES="$2" URL="$3" node -e '
    const { services } = JSON.parse(require("fs").readFileSync(0, "utf8"));
    const { LABEL, SERVICES, URL } = process.env;
    const running = Object.keys(services).sort().join(" ");
    const url = services.api.environment.SPRING_DATASOURCE_URL;
    if (running !== SERVICES) console.log(`::error::${LABEL}: runs "${running}", expected "${SERVICES}"`);
    if (url !== URL) console.log(`::error::${LABEL}: the api uses "${url}", expected "${URL}"`);
    if (running !== SERVICES || url !== URL) process.exit(1);
    console.log(`${LABEL}: ok`);
  '
}

render COMPOSE_PROFILES=local-db \
  | check_database "Local database (COMPOSE_PROFILES=local-db)" "api db web" "jdbc:postgresql://db:5432/check"

render SPRING_DATASOURCE_URL=jdbc:postgresql://managed.example:5432/check?sslmode=require \
  | check_database "Managed database (SPRING_DATASOURCE_URL)" "api web" "jdbc:postgresql://managed.example:5432/check?sslmode=require"
