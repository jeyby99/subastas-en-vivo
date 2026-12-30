# Used by the other scripts of this folder. `client` runs a PostgreSQL program against the database of
# this server: the managed one of SPRING_DATASOURCE_URL (GPW-200) or, without it, the db container.

# Reads an environment property of Beanstalk, or the variable with its name (the check in CI).
property() {
  echo "${!1:-$(/opt/elasticbeanstalk/bin/get-config environment -k "$1" 2> /dev/null || true)}"
}

db=
url=$(property SPRING_DATASOURCE_URL)
if [[ "$url" =~ ^jdbc:postgresql://([^:/?]+)(:([0-9]+))?/([^?]+)(\?sslmode=([a-z-]+))?$ ]]; then
  export PGHOST=${BASH_REMATCH[1]} PGPORT=${BASH_REMATCH[3]:-5432} PGDATABASE=${BASH_REMATCH[4]} \
    PGSSLMODE=${BASH_REMATCH[6]:-prefer} PGUSER PGPASSWORD
  PGUSER=$(property POSTGRES_USER)
  PGPASSWORD=$(property POSTGRES_PASSWORD)
elif [ -n "$url" ]; then
  echo "SPRING_DATASOURCE_URL has a form that this script does not know" >&2
  exit 1
else
  db=$(docker ps -q --filter label=com.docker.compose.service=db | head -n 1)
  [ -n "$db" ] || { echo "The db container is not running and SPRING_DATASOURCE_URL is not set" >&2; exit 1; }
fi

client() {
  if [ -n "$db" ]; then
    # Inside the container PostgreSQL trusts the local user, so no password is needed here.
    docker exec -i "$db" sh -c 'export PGUSER="$POSTGRES_USER" PGDATABASE="$POSTGRES_DB"; exec "$@"' sh "$@"
  else
    # Only the names of the variables: the password is not part of the command.
    docker run --rm -i -e PGHOST -e PGPORT -e PGDATABASE -e PGSSLMODE -e PGUSER -e PGPASSWORD \
      postgres:17-alpine "$@"
  fi
}

# One line per table: its name and its number of rows.
count_rows() {
  client psql -XqtA -F ' ' -v ON_ERROR_STOP=1 -c "SELECT table_name, (xpath('/row/n/text()',
    query_to_xml(format('SELECT count(*) AS n FROM %I.%I', table_schema, table_name), false, true, '')))[1]
    FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' ORDER BY 1"
}
