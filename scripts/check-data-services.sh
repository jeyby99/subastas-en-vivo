#!/usr/bin/env bash
# Runs infra/beanstalk/create-data-services.sh (GPW-200) against a pretend AWS that only remembers what
# was created. It needs no account and creates nothing:
#
#   bash scripts/check-data-services.sh
#
# It does not prove that AWS accepts each option: the first run with the real account does.
set -euo pipefail

script=$(cd "$(dirname "$0")/.." && pwd)/infra/beanstalk/create-data-services.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "::error::$1"; exit 1; }

mkdir -p "$work/bin"
cat > "$work/bin/aws" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
state=$PRETEND_AWS
echo "$*" >> "$state/calls"
value() { # value <option> <arguments>
  local option=$1
  shift
  while [ "$1" != "$option" ]; do shift; done
  echo "$2"
}
has() { if [ -e "$state/$1" ]; then echo "$2"; else echo None; fi; }
or_not_found() { if [ -e "$state/$1" ]; then echo "$2"; else echo "An error occurred ($3)" >&2; exit 254; fi; }
case "$1 $2" in
  "ec2 describe-vpcs") echo vpc-1 ;;
  "ec2 describe-subnets") if [ -e "$state/no-subnets" ]; then echo "An error occurred (AccessDenied)" >&2; exit 254; fi
    if [ -e "$state/one-subnet" ]; then echo subnet-1; else printf 'subnet-1\tsubnet-2\n'; fi ;;
  "ec2 describe-security-groups")
    case "$*" in
      *'FromPort==`5432`'*) has rule-5432 sg-app ;;
      *'FromPort==`6379`'*) has rule-6379 sg-app ;;
      *-app*) has app sg-app ;;
      *-data*) has data sg-data ;;
    esac ;;
  "ec2 create-security-group") case "$*" in *-app*) touch "$state/app"; echo sg-app ;; *) touch "$state/data"; echo sg-data ;; esac ;;
  "ec2 authorize-security-group-ingress") touch "$state/rule-$(value --port "$@")" ;;
  "ec2 create-tags") ;;
  "rds describe-db-subnet-groups") or_not_found db-subnets name DBSubnetGroupNotFoundFault ;;
  "rds create-db-subnet-group") touch "$state/db-subnets" ;;
  "rds describe-db-instances") if [ -e "$state/denied" ]; then echo "An error occurred (AccessDenied)" >&2; exit 254; fi
    or_not_found database name DBInstanceNotFound ;;
  "rds create-db-instance") file=$(value --cli-input-json "$@"); cp "${file#file://}" "$state/database" ;;
  "elasticache describe-cache-subnet-groups") or_not_found cache-subnets name CacheSubnetGroupNotFoundFault ;;
  "elasticache create-cache-subnet-group") touch "$state/cache-subnets" ;;
  "elasticache describe-replication-groups") or_not_found cache name ReplicationGroupNotFoundFault ;;
  "elasticache create-replication-group") touch "$state/cache" ;;
  "ssm put-parameter") file=$(value --cli-input-json "$@"); cp "${file#file://}" "$state/password" ;;
  "ssm get-parameter") case "$*" in
      *--with-decryption*) sed -E 's/.*"Value": "([^"]+)".*/\1/' "$state/password" ;;
      *) or_not_found password name ParameterNotFound ;;
    esac ;;
  "rds wait" | "elasticache wait") ;;
  *) echo "Unexpected: aws $*" >&2; exit 1 ;;
esac
STUB
chmod +x "$work/bin/aws"
export PATH="$work/bin:$PATH" PRETEND_AWS=$work/aws
mkdir "$PRETEND_AWS"
changes() { grep -cE '^[a-z0-9]+ (create|put|authorize|delete|modify)-' "$PRETEND_AWS/calls" || true; }

if bash "$script" test 2> /dev/null; then fail "Only qa and prod are valid"; fi
if bash "$script" qa --aply 2> /dev/null; then fail "A misspelled option must stop the script"; fi

bash "$script" qa > "$work/preview"
[ "$(changes)" = 0 ] || fail "Without --apply nothing may be created"
grep -q "Nothing was created" "$work/preview" || fail "The preview must say that it created nothing"
echo "Preview creates nothing: ok"

touch "$PRETEND_AWS/denied"
if bash "$script" qa --apply > /dev/null 2>&1; then fail "A denied question must stop the script"; fi
rm -f "$PRETEND_AWS/denied"
before=$(changes)
for problem in no-subnets one-subnet; do
  touch "$PRETEND_AWS/$problem"
  if bash "$script" qa --apply > /dev/null 2>&1; then fail "$problem: it must stop"; fi
  [ "$(changes)" = "$before" ] || fail "$problem: it must create nothing"
  rm "$PRETEND_AWS/$problem"
done
echo "Stops when AWS denies a question: ok"

bash "$script" qa --apply > "$work/first" 2>&1
calls=$PRETEND_AWS/calls
grep -E '^rds create-db-instance' "$calls" | grep -e '--no-publicly-accessible' | grep -e '--storage-encrypted' \
  | grep -qe '--deletion-protection' || fail "The database must be private, encrypted and protected"
grep -E '^elasticache create-replication-group' "$calls" | grep -qe ' --transit-encryption-enabled' \
  || fail "The cache must encrypt its connections"
grep authorize "$calls" | grep -qE 'cidr|0\.0\.0\.0' && fail "No port may be open to addresses"
[ "$(grep authorize "$calls" | grep -c -e '--source-group sg-app')" = 2 ] || fail "Both ports only from the instances"
echo "Private and encrypted: ok"

password=$(sed -E 's/.*"MasterUserPassword": "([^"]+)".*/\1/' "$PRETEND_AWS/database")
[ "${#password}" = 48 ] || fail "The database must get the password of Parameter Store"
if grep -q "$password" "$work/first" "$calls"; then fail "The password must not be printed or be an argument"; fi
echo "Password never shown: ok"

before=$(changes)
bash "$script" qa --apply > /dev/null
[ "$(changes)" = "$before" ] || fail "A second run must create nothing"
if grep -E '^(ec2 create-sec|rds create|elasticache create|ssm put)' "$calls" | grep -q prod; then fail "QA must not touch PROD"; fi
echo "Second run creates nothing: ok"
