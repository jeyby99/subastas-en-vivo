#!/bin/sh
# Starts the read replica of the local stack (GPW-227). The first time it copies the primary (db); then
# PostgreSQL follows its changes. It starts again from a new copy if the primary is another database now,
# for example after "docker compose down -v" of only one volume.
set -eu
primary="host=db user=$POSTGRES_USER password=$POSTGRES_PASSWORD"
system_id() { sed -n 's/^Database system identifier: *//p'; }

if [ -s "$PGDATA/PG_VERSION" ]; then
  mine=$(pg_controldata "$PGDATA" | system_id)
  theirs=$(psql "$primary dbname=$POSTGRES_DB" -Atc 'select system_identifier from pg_control_system()')
  [ "$mine" = "$theirs" ] || { echo "The primary is another database: copying it again"; rm -rf "${PGDATA:?}"/*; }
fi
if [ ! -s "$PGDATA/PG_VERSION" ]; then
  pg_basebackup --dbname "$primary" --pgdata "$PGDATA" --write-recovery-conf --wal-method stream --checkpoint fast
fi
chmod 700 "$PGDATA"
exec postgres
