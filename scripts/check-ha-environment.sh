#!/usr/bin/env bash
# Runs infra/beanstalk/create-ha-environment.sh (GPW-200) against a pretend AWS that only remembers what
# was created. It needs no account and creates nothing:
#
#   bash scripts/check-ha-environment.sh
#
# It does not prove that AWS accepts each option: the first run with the real account does.
set -euo pipefail

script=$(cd "$(dirname "$0")/.." && pwd)/infra/beanstalk/create-ha-environment.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "::error::$1"; exit 1; }

mkdir -p "$work/bin" "$work/aws"
cat > "$work/bin/curl" <<'STUB'
#!/usr/bin/env bash
if [ -e "$PRETEND_AWS/old-version" ]; then echo '<!doctype html>'; else echo '{"status":"UP"}'; fi
STUB
cat > "$work/bin/aws" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
state=$PRETEND_AWS
echo "$*" >> "$state/calls"
settings() { for arg in "$@"; do case "$arg" in file://*) cat "${arg#file://}" ;; esac; done; }
case "$1 $2" in
  "elasticbeanstalk describe-environments")
    case "$*" in
      *-ha*.Status*) if [ -e "$state/environment" ]; then echo Ready; else echo None; fi ;;
      *-ha*.CNAME*) echo new.example.test ;;
      *.VersionLabel*) echo v7 ;;
      *.EndpointURL*) echo 198.51.100.7 ;;
      *.SolutionStackName*) echo "64bit Amazon Linux 2023 running Docker" ;;
    esac ;;
  "elasticbeanstalk describe-configuration-settings")
    case "$*" in
      *listener:443*) if [ -e "$state/https" ]; then echo arn:certificate; else echo None; fi ;;
      *) cat "$state/current.json" ;;
    esac ;;
  "elasticbeanstalk create-environment") settings "$@" > "$state/environment" ;;
  "elasticbeanstalk update-environment") settings "$@" > "$state/https" ;;
  "elasticbeanstalk wait") ;;
  "elasticbeanstalk describe-application-versions") echo s3://bucket/v7.zip ;;
  "s3 cp") python3 -c 'import sys, zipfile
zipfile.ZipFile(sys.argv[1], "w").writestr("docker-compose.yml", sys.argv[2])' "${@: -1}" "$(cat "$state/compose")" ;;
  "ec2 describe-security-groups") echo sg-app ;;
  "ec2 describe-instance-type-offerings") printf 'us-east-1a\tus-east-1b\tus-east-1c\n' ;;
  "ec2 describe-subnets") printf 'vpc-1\tsubnet-a,subnet-b\n' ;;
  "rds describe-db-instances")
    if [ -e "$state/database" ]; then echo database.example.test; else echo "(DBInstanceNotFound)" >&2; exit 254; fi ;;
  "elasticache describe-replication-groups")
    if [ -e "$state/cache" ]; then echo cache.example.test; else echo "(ReplicationGroupNotFoundFault)" >&2; exit 254; fi ;;
  "ssm get-parameter") echo new-database-password ;;
  "sts get-caller-identity") echo 123 ;;
  "iam get-role" | "iam get-instance-profile")
    if [ -e "$state/$2" ]; then
      case "$*" in *InstanceProfileName*) echo live-auctions-qa-server ;; *) cat "$state/$2" ;; esac
    else echo "(NoSuchEntity)" >&2; exit 254; fi ;;
  "iam create-role") echo "$*" | grep -q '"ec2.amazonaws.com"'; echo live-auctions-qa-server > "$state/get-role" ;;
  "iam create-instance-profile") echo None > "$state/get-instance-profile" ;;
  "iam add-role-to-instance-profile") echo live-auctions-qa-server > "$state/get-instance-profile" ;;
  "iam attach-role-policy") ;;
  "iam put-role-policy") while [ "$1" != --policy-document ]; do shift; done; echo "$2" > "$state/policy" ;;
  "acm list-certificates") if [ -e "$state/certificate" ]; then echo arn:certificate; else echo None; fi ;;
  "acm request-certificate") touch "$state/certificate"; echo arn:certificate ;;
  "acm describe-certificate")
    case "$*" in
      *Certificate.Status*) if [ -e "$state/issued" ]; then echo ISSUED; else echo PENDING_VALIDATION; fi ;;
      *) printf 'CNAME\t_abc.example.test.\t_xyz.acm-validations.aws.\n' ;;
    esac ;;
  *) echo "Unexpected: aws $*" >&2; exit 1 ;;
esac
STUB
chmod +x "$work/bin/aws" "$work/bin/curl"
export PATH="$work/bin:$PATH" PRETEND_AWS=$work/aws ACM_WAIT=0 IAM_WAIT=0
calls=$PRETEND_AWS/calls
cat > "$PRETEND_AWS/current.json" <<'JSON'
{"OptionSettings": [
  {"Namespace": "aws:elasticbeanstalk:environment", "OptionName": "ServiceRole", "Value": "service-role"},
  {"Namespace": "aws:autoscaling:launchconfiguration", "OptionName": "IamInstanceProfile", "Value": "instance-role"},
  {"Namespace": "aws:elasticbeanstalk:application:environment", "OptionName": "APP_JWT_SECRET", "Value": "secret-jwt"},
  {"Namespace": "aws:elasticbeanstalk:application:environment", "OptionName": "STRIPE_SECRET_KEY", "Value": "secret-stripe"},
  {"Namespace": "aws:elasticbeanstalk:application:environment", "OptionName": "POSTGRES_PASSWORD", "Value": "secret-old"},
  {"Namespace": "aws:elasticbeanstalk:application:environment", "OptionName": "COMPOSE_PROFILES", "Value": "local-db"},
  {"Namespace": "aws:elasticbeanstalk:application:environment", "OptionName": "BACKUP_TARGET", "Value": "s3://bucket/qa"},
  {"Namespace": "aws:elasticbeanstalk:application:environment", "OptionName": "APP_CORS_ALLOWED_ORIGINS", "Value": "https://domain.test"}
]}
JSON
changes() { grep -cE '^[a-z0-9]+ (create|put|request|update|delete|terminate|attach|add)-' "$calls" || true; }

stops_with() {
  if bash "$script" qa --apply > "$work/stopped" 2>&1; then fail "It must stop: $1"; fi
  grep -q "missing: $1" "$work/stopped" || { cat "$work/stopped"; fail "It must say what is missing: $1"; }
}
supports_managed_services() {
  echo 'SPRING_DATASOURCE_URL: ${SPRING_DATASOURCE_URL:-jdbc:postgresql://db:5432/${POSTGRES_DB}}' > "$PRETEND_AWS/compose"
  echo 'APP_VALKEY_URL: ${APP_VALKEY_URL:-}' >> "$PRETEND_AWS/compose"
}
supports_managed_services
stops_with "the database"
touch "$PRETEND_AWS/database"
stops_with "the database, the cache"
touch "$PRETEND_AWS/cache" "$PRETEND_AWS/old-version"
stops_with "/health/api"
rm "$PRETEND_AWS/old-version"
echo 'SPRING_DATASOURCE_URL: jdbc:postgresql://db:5432/${POSTGRES_DB}' > "$PRETEND_AWS/compose"
stops_with "a version of live-auctions-api-qa that can use a database"
supports_managed_services
sed -i /VALKEY/d "$PRETEND_AWS/compose"
stops_with "a version of live-auctions-api-qa that can use a database and a cache"
supports_managed_services
echo "Stops when something it needs is missing: ok"

bash "$script" qa > /dev/null
[ "$(changes)" = 0 ] || fail "Without --apply nothing may be created"
echo "Preview creates nothing: ok"

bash "$script" qa --apply > "$work/first" 2>&1 || { cat "$work/first"; fail "The first run failed"; }
grep -q "_abc.example.test" "$work/first" || fail "It must show the record for the instructor"
grep '^elasticbeanstalk create-environment' "$calls" | grep -q -e '--environment-name live-auctions-qa-ha .*--version-label v7' \
  || fail "The new environment must run the version of the current one"
python3 - "$PRETEND_AWS/environment" <<'PY' || fail "The settings of the new environment are wrong"
import json, sys

got = {(option["Namespace"].rsplit("aws:", 1)[1], option["OptionName"]): option["Value"]
       for option in json.load(open(sys.argv[1]))}
props, health = "elasticbeanstalk:application:environment", "elasticbeanstalk:environment:process:default"
expected = {
    ("elasticbeanstalk:environment", "EnvironmentType"): "LoadBalanced",
    ("elasticbeanstalk:environment", "LoadBalancerType"): "application",
    ("autoscaling:asg", "MinSize"): "2", ("autoscaling:asg", "MaxSize"): "2",
    ("ec2:vpc", "Subnets"): "subnet-a,subnet-b",
    ("autoscaling:launchconfiguration", "SecurityGroups"): "sg-app",
    ("autoscaling:launchconfiguration", "IamInstanceProfile"): "live-auctions-qa-server",
    ("elasticbeanstalk:environment", "ServiceRole"): "service-role",
    ("elasticbeanstalk:command", "DeploymentPolicy"): "Rolling", ("elasticbeanstalk:command", "BatchSize"): "1",
    (health, "HealthCheckPath"): "/health/api",
    (props, "SPRING_DATASOURCE_URL"): "jdbc:postgresql://database.example.test:5432/live_auctions?sslmode=require",
    (props, "POSTGRES_PASSWORD"): "new-database-password",
    (props, "APP_VALKEY_URL"): "rediss://cache.example.test:6379",
    (props, "APP_JWT_SECRET"): "secret-jwt", (props, "STRIPE_SECRET_KEY"): "secret-stripe",
    (props, "APP_CORS_ALLOWED_ORIGINS"):
        "https://domain.test,http://live-auctions-qa-ha.us-east-1.elasticbeanstalk.com",
    # The server must not start its own database or copy it.
    (props, "COMPOSE_PROFILES"): None, (props, "BACKUP_TARGET"): None,
    # No HTTPS listener without a certificate: AWS would reject the environment.
    ("elbv2:listener:443", "Protocol"): None,
}
wrong = {key: got.get(key) for key, value in expected.items() if got.get(key) != value}
for (namespace, name), value in wrong.items():
    print(f"  {namespace} {name}: {'unexpected value' if 'PASS' in name or 'KEY' in name else value}")
sys.exit(bool(wrong))
PY
echo "Settings of the new environment: ok"

if grep -E '^iam ' "$calls" | grep -qvE -e '-name live-auctions-qa-server( |$)'; then fail "Only the role of QA may change"; fi
python3 - "$PRETEND_AWS/policy" <<'PY' || fail "The servers of QA may write only the copies of QA"
import json, sys

allow, deny = json.load(open(sys.argv[1]))["Statement"]
bucket = "arn:aws:s3:::live-auctions-backups-123/"
own = [bucket + "qa/*", bucket + "qa-replaced/*"]
sys.exit(allow != {"Effect": "Allow", "Action": "s3:PutObject", "Resource": own}
         or deny != {"Effect": "Deny", "Action": "s3:PutObject",
                     "NotResource": own + ["arn:aws:s3:::elasticbeanstalk-*/resources/*"]})
PY
echo "The servers have the role of their own environment: ok"

before=$(changes)
bash "$script" qa --apply > /dev/null
[ "$(changes)" = "$before" ] || fail "A second run must change nothing"
touch "$PRETEND_AWS/issued"
bash "$script" qa --apply > /dev/null
grep -q '"SSLCertificateArns", "Value": "arn:certificate"' "$PRETEND_AWS/https" || fail "It must add HTTPS once the certificate is issued"
python3 -m json.tool "$PRETEND_AWS/https" > /dev/null || fail "The HTTPS settings must be valid JSON"
before=$(changes)
bash "$script" qa --apply > /dev/null
[ "$(changes)" = "$before" ] || fail "With HTTPS on, another run must change nothing"
echo "HTTPS only with a certificate, and once: ok"

if grep -qE 'secret-|new-database-password' "$work/first" "$calls"; then fail "No secret may be printed or be an argument"; fi
if grep -E '^elasticbeanstalk (create|update|terminate)' "$calls" | grep -qvE 'environment-name live-auctions-qa-ha '; then
  fail "The current environment must not change"
fi
echo "No secret shown and the current environment untouched: ok"
