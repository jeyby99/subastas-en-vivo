#!/usr/bin/env bash
# Proves that the API can go back to its previous version (GPW-92). Flyway never undoes a migration, so
# the previous version must work on the tables that the new one leaves.
#
#   bash scripts/check-api-rollback.sh <image of this commit> <previous image>
#
# With a temporary PostgreSQL: the new version migrates it and writes data; then the previous one must
# start on it, show that data and write more. Everything runs in a Docker network without a way out: no
# port is published, and the pretend Stripe key never leaves it. Needs Docker and jq.
set -euo pipefail

[ "$#" = 2 ] || { echo "Usage: bash scripts/check-api-rollback.sh <new image> <previous image>" >&2; exit 2; }
new=$1 previous=$2
net=rollback-check-$$ db=rollback-check-$$-db api=rollback-check-$$-api
work=$(mktemp -d)
finish() {
  docker rm -fv "$api" "$db" > /dev/null 2>&1 || true
  docker network rm "$net" > /dev/null 2>&1 || true
  rm -rf "$work"
}
trap finish EXIT
fail() {
  echo "Last lines of the log of the API:"
  docker logs --tail 60 "$api" 2>&1 | cut -c 1-400 || true
  echo "::error::$1"
  exit 1
}
no_way_back() {
  fail "$1 After this commit is deployed, nobody can go back to $previous. Make the migration compatible: add now, and remove or rename in a later release."
}

sql() { docker exec -i "$db" psql -XqtA -v ON_ERROR_STOP=1 -U check -d check; }
call() { # call <path> [JSON to send] [token]
  docker exec "$api" wget -qO- -T 20 --header "Content-Type: application/json" \
    --header "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    ${3:+--header "Authorization: Bearer $3"} ${2:+--post-data "$2"} "http://127.0.0.1:8080$1"
}
start() { # start <image>: fails if the API stops or is not healthy in two minutes
  docker rm -fv "$api" > /dev/null 2>&1 || true
  docker run -d --name "$api" --network "$net" --env-file "$work/env" "$1" > /dev/null
  local try
  for ((try = 0; try < 60; try++)); do
    [ "$(docker inspect -f '{{.State.Running}}' "$api")" = true ] || return 1
    if call /actuator/health 2> /dev/null | grep -q '"UP"'; then return 0; fi
    sleep 2
  done
  return 1
}
publish() { # publish <title>: prints the id of the new auction
  call /api/auctions "{\"title\": \"$1\", \"description\": \"\", \"category\": \"CAMERAS\",
    \"startingPrice\": 120, \"closesAt\": \"$(date -u -d '+1 hour' +%Y-%m-%dT%H:%M:%SZ)\"}" "$seller" | jq -er .id
}
# Ends an auction now and waits until the API closes it and saves the charge of the winner.
close_and_charge() { # close_and_charge <auction id>
  local try
  sql <<< "UPDATE auctions SET closes_at = now() WHERE id = '$1'"
  for ((try = 0; try < 20; try++)); do
    if [ "$(sql <<< "SELECT count(*) FROM payment_attempts p JOIN bids b ON b.id = p.bid_id
      WHERE b.auction_id = '$1'")" = 1 ]; then return 0; fi
    sleep 1
  done
  return 1
}

# Apart, so that a failure of Docker Hub does not look like a version that does not start.
docker image inspect "$previous" > /dev/null 2>&1 || docker pull -q "$previous" > /dev/null \
  || fail "Docker Hub did not give $previous. Run the job again."
echo "Previous version: $(docker image inspect -f '{{.Id}}, created {{.Created}}' "$previous")"

docker network create --internal "$net" > /dev/null
docker run -d --name "$db" --network "$net" -e POSTGRES_USER=check -e POSTGRES_DB=check \
  -e POSTGRES_PASSWORD=check postgres:17-alpine > /dev/null
timeout 60 sh -c "until docker exec $db pg_isready -q -h 127.0.0.1 -U check; do sleep 1; done"
cat > "$work/env" <<ENV
SPRING_DATASOURCE_URL=jdbc:postgresql://$db:5432/check
SPRING_DATASOURCE_USERNAME=check
SPRING_DATASOURCE_PASSWORD=check
APP_JWT_SECRET=$(openssl rand -base64 48 | tr -d '\n')
STRIPE_SECRET_KEY=sk_test_pretend
ENV

echo "1/4 The version of this commit creates the tables"
start "$new" || fail "The version of this commit does not start on an empty database."
schema=$(sql <<< "SELECT max(version::int) FROM flyway_schema_history WHERE success")
echo "  schema version $schema"

echo "2/4 It writes data: two users, two auctions, bids and a charge on a saved card"
password=$(openssl rand -hex 12)
register() {
  call /api/auth/register "{\"displayName\": \"$1\", \"email\": \"$1@example.test\", \"password\": \"$password\", \"city\": \"Quito\"}" | jq -er .token
}
seller=$(register seller) || fail "The new version does not register a user."
buyer=$(register buyer) || fail "The new version does not register a user."
sold=$(publish "Sold before") || fail "The new version does not publish an auction."
open=$(publish "Still open") || fail "The new version does not publish an auction."
for auction in "$sold" "$open"; do
  call "/api/auctions/$auction/bids" '{"amount": 120}' "$buyer" > /dev/null || fail "The new version does not accept a bid."
done
# Stripe confirms a card with a signed event, so here it is written by hand.
sql <<'SQL'
INSERT INTO payment_customers (user_id, customer_reference, created_at)
  SELECT id, 'cus_check', now() FROM users WHERE email = 'buyer@example.test';
INSERT INTO card_registrations (id, user_id, setup_reference, payment_method_reference, created_at, verified_at)
  SELECT gen_random_uuid(), user_id, 'seti_check', 'pm_check', now(), now() FROM payment_customers;
SQL
close_and_charge "$sold" || fail "The new version does not save the charge of a winner."

echo "3/4 The previous version, $previous, starts on the same database"
docker stop "$api" > /dev/null
start "$previous" || no_way_back "The previous version does not start on schema version $schema."
docker logs "$api" 2>&1 | grep -iE "flyway|migrat|schema|Started " | cut -c 1-250 | sed 's/^/  /'

echo "4/4 It shows that data and writes more"
call /api/auctions > "$work/catalogue" || no_way_back "The catalogue of the previous version fails."
for auction in "$sold" "$open"; do
  jq -e --arg id "$auction" 'any(.[]; .id == $id)' "$work/catalogue" > /dev/null \
    || no_way_back "The previous version does not show an auction of the new one."
done
buyer=$(call /api/auth/login "{\"email\": \"buyer@example.test\", \"password\": \"$password\"}" | jq -er .token) \
  || no_way_back "A user of the new version cannot sign in to the previous one."
call "/api/auctions/$open/bids" '{"amount": 500}' "$buyer" > /dev/null \
  || no_way_back "The previous version does not accept a bid."
close_and_charge "$open" || no_way_back "The previous version does not save the charge of a winner."
echo "Going back from schema version $schema to $previous: ok, in $SECONDS seconds"
