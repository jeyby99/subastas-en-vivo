#!/usr/bin/env bash
# Proves that the newest backup of QA or PROD can be restored (GPW-92). The account owner runs it in AWS
# CloudShell (us-east-1), at least once per sprint:
#
#   bash restore-backup.sh qa|prod            # the newest copy
#   bash restore-backup.sh qa|prod <copy>     # this one, of any age (restore-server.sh uses it)
#
# It restores into a temporary PostgreSQL without network and deletes it at the end: QA and PROD do not
# change. It fails if the newest copy is older than 25 hours, so it also finds a backup that stopped.
set -euo pipefail
umask 077

case "${1:-}" in
  qa | prod) ;;
  *) echo "Usage: bash restore-backup.sh qa|prod [<copy>.dump]" >&2; exit 2 ;;
esac
export AWS_DEFAULT_REGION=us-east-1 AWS_PAGER=""
bucket=${BACKUP_BUCKET:-live-auctions-backups-$(aws sts get-caller-identity --query Account --output text)}
name=restore-check-$$
work=$(mktemp -d)
trap 'docker rm -f "$name" > /dev/null 2>&1 || true; rm -rf "$work"' EXIT

# The names start with the date, so the last one in order is the newest.
file=${2:-$(aws s3 ls "s3://$bucket/$1/" | awk '{print $4}' | grep '\.dump$' | sort | tail -n 1 || true)}
[ -n "$file" ] || { echo "There is no backup in s3://$bucket/$1/" >&2; exit 1; }
taken=$(sed -E 's/T([0-9]{2})-([0-9]{2})-([0-9]{2})Z\.dump$/ \1:\2:\3 UTC/' <<< "$file")
age=$((($(date +%s) - $(date -d "$taken" +%s)) / 3600))
echo "Copy: $file, $age hours old"
[ -n "${2:-}" ] || [ "$age" -lt 25 ] || { echo "It is older than 25 hours: the daily backup is not running" >&2; exit 1; }

start=$(date +%s)
aws s3 cp --only-show-errors "s3://$bucket/$1/$file" "$work/$file"
docker run -d --name "$name" --network none -e POSTGRES_HOST_AUTH_METHOD=trust postgres:17-alpine > /dev/null
# The image restarts PostgreSQL once at the beginning; it listens on TCP only when it is really ready.
timeout 60 sh -c "until docker exec $name pg_isready -q -h 127.0.0.1 -U postgres; do sleep 1; done"
docker exec -i "$name" pg_restore -U postgres -d postgres --no-owner --exit-on-error < "$work/$file"

for table in users items auctions bids payment_attempts; do
  echo "$table: $(docker exec "$name" psql -U postgres -tAc "SELECT count(*) FROM $table") rows"
done
echo "Restored in $(($(date +%s) - start)) seconds"
