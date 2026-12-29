#!/usr/bin/env bash
# Moves the data of the db container to a managed database and back (GPW-200) with the real scripts of
# the server and two temporary PostgreSQL. A folder takes the place of S3: it needs Docker, not AWS.
#
#   bash scripts/check-database-copy.sh
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
bin=$root/infra/beanstalk/.platform/bin
work=$(mktemp -d)
old=copy-check-old-$$ managed=copy-check-managed-$$
trap 'docker rm -f "$old" "$managed" > /dev/null 2>&1 || true; rm -rf "$work"' EXIT
fail() { echo "::error::$1"; exit 1; }

mkdir -p "$work/bin" "$work/s3"
cat > "$work/bin/aws" <<STUB
#!/usr/bin/env bash
[ "\$1 \$2" = "s3 cp" ] || { echo "Unexpected: aws \$*" >&2; exit 1; }
cp "\$4" "\${5/s3:\/\/check/$work/s3}"
STUB
chmod +x "$work/bin/aws"
export PATH="$work/bin:$PATH" BACKUP_TARGET=s3://check POSTGRES_USER=check POSTGRES_PASSWORD=check-password

start() { # start <name> <options>
  docker run -d --name "$@" -e POSTGRES_USER -e POSTGRES_PASSWORD -e POSTGRES_DB=check postgres:17-alpine > /dev/null
}
start "$old" --label com.docker.compose.service=db
start "$managed"
for name in "$old" "$managed"; do
  timeout 60 sh -c "until docker exec $name pg_isready -q -h 127.0.0.1 -U check; do sleep 1; done"
done
address=$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$managed")
url=jdbc:postgresql://$address:5432/check
sql() { docker exec -i "$1" psql -qtA -v ON_ERROR_STOP=1 -U check -d check; }
# The scripts as they run on a server of the old environment, and on one of the new environment.
on_old() { bash "$bin/$1.sh" "${@:2}"; }
on_new() { SPRING_DATASOURCE_URL=$url bash "$bin/$1.sh" "${@:2}"; }
newest() { find "$work/s3" -name '*.dump' | sort | tail -n 1; }

# Both have the schema, because the API of the new environment has already started once.
for name in "$old" "$managed"; do
  cat "$root"/apps/api/src/main/resources/db/migration/V*.sql | sql "$name"
done
sql "$old" <<'SQL'
INSERT INTO users (email, password_hash, display_name, city)
SELECT 'user' || n || '@example.test', 'not-a-hash', 'Usuario ñ ' || n, 'Quito' FROM generate_series(1, 25) n;
INSERT INTO items (seller_id, title, category, starting_price) SELECT id, 'Camera', 'CAMERAS', 10 FROM users LIMIT 3;
SQL

on_old backup-database
on_new restore-database < "$(newest)" > /dev/null
on_old count-rows > "$work/old.txt"
on_new count-rows > "$work/new.txt"
grep -qx "users 25" "$work/new.txt" || fail "The managed database must have the 25 users"
diff "$work/old.txt" "$work/new.txt" || fail "Every table must have the same rows in both databases"
[ "$(sql "$managed" <<< "SELECT display_name FROM users WHERE email = 'user7@example.test'")" = "Usuario ñ 7" ] \
  || fail "The text must arrive unchanged"
echo "From the db container to the managed database: ok"

# New rows need their own numbers: the counters must move with the data.
sql "$managed" <<< "INSERT INTO users (email, password_hash, display_name, city) VALUES ('new@example.test', 'x', 'New', 'Quito');" \
  || fail "The managed database must accept new rows"
if on_new restore-database < "$(newest)" 2> "$work/error"; then fail "It must not replace data without --replace"; fi
grep -q -e "--replace" "$work/error" || fail "It must say how to replace the data"
if head -c 2000 "$(newest)" | on_new restore-database --replace 2> /dev/null; then fail "Half a copy must be rejected"; fi
on_new count-rows | grep -qx "users 26" || fail "A rejected copy must leave the data as it was"
# A server that stops in the middle: psql receives only the first users of the copy.
cat > "$work/bin/docker" <<STUB
#!/usr/bin/env bash
if [ -n "\${CUT_RESTORE:-}" ] && [[ "\$*" == *" psql "* && "\$*" != *" -c "* ]]; then
  awk '{print} /^COPY public.users /{start = NR} start && NR == start + 3 {exit}' | "$(command -v docker)" "\$@"
else
  exec "$(command -v docker)" "\$@"
fi
STUB
chmod +x "$work/bin/docker"
CUT_RESTORE=1 on_new restore-database --replace < "$(newest)" > /dev/null 2>&1 || true
on_new count-rows | grep -qx "users 26" || fail "A restore cut in the middle must leave the data as it was"
echo "Never replaces data by mistake: ok"

if SPRING_DATASOURCE_URL="$url?sslmode=require" bash "$bin/count-rows.sh" 2> /dev/null; then
  fail "With sslmode=require it must not send the data without encryption"
fi

# Going back: the user created after the move must not be lost.
sleep 1 # the name of a copy has seconds
on_new backup-database
on_old restore-database --replace < "$(newest)" > /dev/null
# Without /dev/null the second count also reads the pipe, and sometimes takes the rows of the first one.
on_old count-rows | diff - <(on_new count-rows < /dev/null) || fail "Going back must bring every row"
on_old count-rows | grep -qx "users 26" || fail "Going back must bring the new user"
echo "And back to the db container: ok"

docker rm -f "$old" > /dev/null
if on_old backup-database 2> /dev/null; then fail "Without a database the backup must fail"; fi
if on_old count-rows 2> /dev/null; then fail "Without a database the count must fail"; fi
echo "Fails without a database: ok"
