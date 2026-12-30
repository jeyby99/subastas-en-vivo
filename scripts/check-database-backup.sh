#!/usr/bin/env bash
# Runs the real backup and restore scripts of Beanstalk (GPW-92) against a temporary PostgreSQL with the
# schema of the API. A folder takes the place of S3, so it needs Docker but no AWS account.
#
#   bash scripts/check-database-backup.sh
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
backup=$root/infra/beanstalk/.platform/bin/backup-database.sh
restore=$root/infra/beanstalk/restore-backup.sh
work=$(mktemp -d)
db=backup-check-$$
trap 'docker rm -f "$db" > /dev/null 2>&1 || true; rm -rf "$work"' EXIT
fail() { echo "::error::$1"; exit 1; }

# A stand-in for the two "aws s3" commands of the scripts: s3://check/... is the folder $work/s3/...
mkdir -p "$work/bin" "$work/s3/qa"
cat > "$work/bin/aws" <<STUB
#!/usr/bin/env bash
set -euo pipefail
path() { echo "\${1/s3:\/\/check/$work/s3}"; }
case "\$1 \$2" in
  "s3 cp") cp "\$(path "\$4")" "\$(path "\$5")" ;;
  "s3 ls") ls -l "\$(path "\$3")" | awk 'NR > 1 {print "date", "time", \$5, \$9}' ;;
  *) echo "Unexpected: aws \$*" >&2; exit 1 ;;
esac
STUB
chmod +x "$work/bin/aws"
export PATH="$work/bin:$PATH" BACKUP_BUCKET=check

BACKUP_TARGET='' bash "$backup" | grep "no backup" || fail "Without BACKUP_TARGET the script must do nothing"
if BACKUP_TARGET=s3://check/qa bash "$backup"; then fail "Without a database the script must fail"; fi
if bash "$restore" qa; then fail "Without copies the restore must fail"; fi

docker run -d --name "$db" --label com.docker.compose.service=db -e POSTGRES_USER=check -e POSTGRES_DB=check \
  -e POSTGRES_PASSWORD=check postgres:17-alpine > /dev/null
timeout 60 sh -c "until docker exec $db pg_isready -q -h 127.0.0.1 -U check; do sleep 1; done"
sql() { docker exec -i "$db" psql -q -v ON_ERROR_STOP=1 -U check -d check; }
for migration in "$root"/apps/api/src/main/resources/db/migration/V*.sql; do sql < "$migration"; done
sql <<'SQL'
INSERT INTO users (email, password_hash, display_name, city)
SELECT 'user' || n || '@example.test', 'not-a-hash', 'User ' || n, 'Quito' FROM generate_series(1, 25) n;
INSERT INTO items (seller_id, title, category, starting_price) SELECT id, 'Camera', 'CAMERAS', 10 FROM users LIMIT 3;
SQL

BACKUP_TARGET=s3://check/qa bash "$backup"
bash "$restore" qa | tee "$work/restored.txt"
grep -qx "users: 25 rows" "$work/restored.txt" || fail "The restored copy must have the 25 users"
grep -qx "items: 3 rows" "$work/restored.txt" || fail "The restored copy must have the 3 items"

mv "$work"/s3/qa/*.dump "$work/s3/qa/2026-01-01T08-00-00Z.dump"
if bash "$restore" qa; then fail "A copy older than 25 hours must be reported"; fi
bash "$restore" qa 2026-01-01T08-00-00Z.dump > "$work/restored.txt" || fail "A copy that is given can have any age"
grep -qx "users: 25 rows" "$work/restored.txt" || fail "The copy that is given must have the 25 users"
echo "Backup and restore: ok"
