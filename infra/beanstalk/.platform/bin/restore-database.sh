#!/usr/bin/env bash
# Puts a copy made by backup-database.sh in the database of this server (GPW-200), managed or in the db
# container. The copy comes from the standard input:
#
#   restore-database [--replace] < copy.dump
#
# Stop the api container of every server that uses the database first. If the database already has data,
# it stops, unless --replace is given: then everything in it is replaced by the copy. It is one
# transaction, so a copy that fails leaves the database as it was.
set -euo pipefail
umask 077

[ "$#" = 0 ] || [ "$*" = --replace ] || { echo "Usage: restore-database [--replace] < copy.dump" >&2; exit 2; }
source "$(dirname "$0")/database-client.sh"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cat > "$work/copy.dump"

# The history of Flyway is not data: the API writes it the first time it starts.
count_rows < /dev/null > "$work/before"
if [ "$#" = 0 ] && grep -v '^flyway_schema_history ' "$work/before" | grep -qv ' 0$'; then
  echo "This database already has data. To replace it with the copy: restore-database --replace" >&2
  exit 1
fi

# The whole copy becomes SQL before anything changes, so half a copy is found here. The COMMIT is its last
# line: if the server or the connection stops in the middle, PostgreSQL never receives it and undoes it
# all. (psql --single-transaction would commit the part that arrived.)
{
  echo "BEGIN; SET lock_timeout = '30s'; DROP SCHEMA public CASCADE; CREATE SCHEMA public;"
  client pg_restore --no-owner --no-acl -f - < "$work/copy.dump"
  echo "COMMIT;"
} > "$work/copy.sql"
client psql -Xq -v ON_ERROR_STOP=1 < "$work/copy.sql" > /dev/null
count_rows < /dev/null
