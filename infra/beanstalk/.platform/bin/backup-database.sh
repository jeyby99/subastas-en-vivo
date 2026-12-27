#!/usr/bin/env bash
# Copies the database of this server to S3 (GPW-92). The timer of 50_schedule_backup.sh runs it daily.
# BACKUP_TARGET (s3://<bucket>/<qa|prod>) is an environment property, set by enable-backups.sh. While
# it is not set, nothing happens. The bucket deletes the old copies: this server can only add new ones.
set -euo pipefail
umask 077

target=${BACKUP_TARGET:-$(/opt/elasticbeanstalk/bin/get-config environment -k BACKUP_TARGET 2> /dev/null || true)}
if [[ "$target" != s3://* ]]; then
  echo "BACKUP_TARGET is not set: no backup"
  exit 0
fi

db=$(docker ps -q --filter label=com.docker.compose.service=db | head -n 1)
if [ -z "$db" ]; then
  echo "The db container is not running: no backup" >&2
  exit 1
fi

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
file=$(date -u +%Y-%m-%dT%H-%M-%SZ).dump

# Inside the container PostgreSQL trusts the local user, so no password is needed here.
docker exec "$db" sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc' > "$work/$file"
docker exec -i "$db" pg_restore --list < "$work/$file" > /dev/null
aws s3 cp --only-show-errors "$work/$file" "$target/$file"
echo "Backup $target/$file: $(stat -c %s "$work/$file") bytes"
