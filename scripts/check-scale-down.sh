#!/usr/bin/env bash
# Runs infra/beanstalk/scale-down.sh (GPW-200) against a pretend AWS that remembers what is left. It needs
# no account and deletes nothing:
#
#   bash scripts/check-scale-down.sh
set -euo pipefail

script=$(cd "$(dirname "$0")/.." && pwd)/infra/beanstalk/scale-down.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "::error::$1"; cat "$work/output" 2> /dev/null || true; exit 1; }

mkdir -p "$work/bin"
cat > "$work/bin/curl" <<'STUB'
#!/usr/bin/env bash
cd "$PRETEND_AWS"
case "${*: -1}" in
  http://198.51.100.7/api/auctions) [ ! -e current-down ] ;;
  # What Nginx answers: 502 only when the API is stopped.
  http://new.example.test/health/api)
    code=$(cat new-api 2> /dev/null || echo 502)
    # The load balancer asks one server and then the other.
    if [ "$code" = mixed ]; then code=502; if [ -e asked ]; then code=200; rm asked; else touch asked; fi; fi
    echo "$code"; [ "$code" != 000 ] ;;
  https://grupo2qa.programacionwebuce.net/api/auctions) [ ! -e domain-down ] ;;
  https://d3c4b42o70et93.cloudfront.net/api/auctions) [ ! -e cloudfront-down ] ;;
  https://grupo2qa.programacionwebuce.net) cat page ;;
  *) echo "Unexpected: $*" >&2; false ;;
esac || exit 22
STUB
cat > "$work/bin/aws" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
cd "$PRETEND_AWS"
echo "$*" >> calls
left() { if [ -e "$1" ]; then echo "$2"; else echo None; fi; }
not_found() { [ -e "$1" ] || { echo "(${2}NotFound)" >&2; exit 254; }; }
[ ! -e denied ] || [ "$(cat denied)" != "$1 $2" ] || { echo "AccessDenied" >&2; exit 254; }
case "$1 $2" in
  "ssm get-parameter") not_found marker Parameter; cat marker ;;
  "elasticbeanstalk describe-environments")
    case "$*" in
      *-ha\ *.Status*) left environment "$(cat status 2> /dev/null || echo Ready)" ;;
      *-ha\ *.CNAME*) echo new.example.test ;;
      *.EndpointURL*) echo 198.51.100.7 ;;
    esac ;;
  "elasticbeanstalk terminate-environment") [ -e stuck ] || rm environment ;;
  "elasticbeanstalk wait" | "elasticache wait" | "rds wait") ;;
  "apigatewayv2 get-apis") left api api-1 ;;
  "apigatewayv2 delete-api") rm api ;;
  "apigatewayv2 get-vpc-links") left link link-1 ;;
  "apigatewayv2 delete-vpc-link") if [ -e link-fails ]; then echo "apigatewayv2 get-vpc-links" > denied; else rm link; fi ;;
  "rds describe-db-instances")
    not_found database DBInstance
    case "$*" in *Replica*) left replica live-auctions-qa-replica ;; *) echo available ;; esac ;;
  "rds modify-db-instance") ;;
  "rds delete-db-instance") case "$*" in *-replica*) rm replica ;; *) rm database ;; esac ;;
  "elasticache describe-replication-groups") not_found cache ReplicationGroup; echo available ;;
  "elasticache delete-replication-group") rm cache ;;
  *) echo "Unexpected: aws $*" >&2; exit 1 ;;
esac
STUB
chmod +x "$work/bin/"*
export PATH="$work/bin:$PATH" PRETEND_AWS=$work/aws LINK_SECONDS=0
calls=$PRETEND_AWS/calls

new_case() {
  rm -rf "$PRETEND_AWS"
  mkdir "$PRETEND_AWS"
  (cd "$PRETEND_AWS" && touch calls environment api link database replica cache)
  echo live-auctions-api-qa > "$PRETEND_AWS/marker"
  echo '<meta content="connect-src self">' > "$PRETEND_AWS/page"
}
scale_down() { bash "$script" "$@" > "$work/output" 2>&1; }
changes() { grep -E '^[a-z0-9]+ (delete|terminate|modify|create|update|put)-' "$calls" || true; }

new_case
for wrong in "" "test" "qa --aply"; do
  # shellcheck disable=SC2086
  if scale_down $wrong; then fail "It must reject: $wrong"; fi
done
scale_down qa || fail "The preview failed"
[ -z "$(changes)" ] || fail "Without --apply nothing may be deleted"
echo "Preview deletes nothing: ok"

for problem in current-down new-api-200 new-api-503 new-api-000 new-api-mixed domain-down cloudfront-down marker page denied; do
  new_case
  case "$problem" in
    marker) echo live-auctions-qa-ha > "$PRETEND_AWS/marker" ;;
    page) echo '<meta content="connect-src https://api-1.execute-api.us-east-1.amazonaws.com">' > "$PRETEND_AWS/page" ;;
    new-api-*) echo "${problem##*-}" > "$PRETEND_AWS/new-api" ;; # running, without its database, no answer, one of the two
    denied) echo "rds describe-db-instances" > "$PRETEND_AWS/denied" ;;
    *) touch "$PRETEND_AWS/$problem" ;;
  esac
  if scale_down qa --apply; then fail "$problem: it must stop"; fi
  [ -z "$(changes)" ] || fail "$problem: it must stop before it deletes anything"
done
echo "Deletes nothing while somebody may use it: ok"

new_case
scale_down qa --apply || fail "It failed"
changes | sed -E 's/ --final-db-snapshot-identifier live-auctions-qa-final-[0-9-]+$/ + snapshot/' > "$work/steps"
diff "$work/steps" - <<'STEPS' || fail "The steps are not the expected ones"
apigatewayv2 delete-api --api-id api-1
apigatewayv2 delete-vpc-link --vpc-link-id link-1
elasticbeanstalk terminate-environment --environment-name live-auctions-qa-ha
rds modify-db-instance --db-instance-identifier live-auctions-qa-replica --no-deletion-protection --apply-immediately
rds delete-db-instance --db-instance-identifier live-auctions-qa-replica --skip-final-snapshot
rds modify-db-instance --db-instance-identifier live-auctions-qa --no-deletion-protection --apply-immediately
rds delete-db-instance --db-instance-identifier live-auctions-qa + snapshot
elasticache delete-replication-group --replication-group-id live-auctions-qa
STEPS
before=$(changes)
scale_down qa --apply || fail "The second run failed"
[ "$(changes)" = "$before" ] || fail "A second run must change nothing"
echo "Deletes what costs money, with a last copy of the database: ok"

new_case # it was cut while the environment was being terminated
echo Terminating > "$PRETEND_AWS/status"
echo 000 > "$PRETEND_AWS/new-api"
touch "$PRETEND_AWS/stuck"
if scale_down qa --apply; then fail "The environment is still there"; fi
if grep -q terminate-environment "$calls"; then fail "It must not terminate it twice"; fi
[ ! -e "$PRETEND_AWS/database" ] || fail "It must go on with what is left"
echo "Goes on after a cut: ok"

new_case
touch "$PRETEND_AWS/link-fails"
if scale_down qa --apply; then fail "If AWS does not say whether the connection is left it must stop"; fi
if grep -q terminate-environment "$calls"; then fail "The load balancer goes after the connection that uses it"; fi
echo "Stops when AWS denies a question halfway: ok"

new_case
touch "$PRETEND_AWS/stuck"
if scale_down qa --apply; then fail "If something is left it must fail"; fi
grep -q "still there: environment" "$work/output" || fail "It must say what is left"
echo "Says what is left: ok"
