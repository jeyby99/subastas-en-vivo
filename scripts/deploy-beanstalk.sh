#!/usr/bin/env bash
# Deploys a bundle to a Beanstalk environment and checks that it works (GPW-139, GPW-200). Called by
# deploy-api-beanstalk.yml, which sets the variables:
#
#   bash scripts/deploy-beanstalk.sh <bundle.zip>
set -euo pipefail
: "${APPLICATION:?}" "${BEANSTALK_ENVIRONMENT:?}" "${BUCKET:?}" "${ENV_TAG:?}" "${LABEL:?}"
fail() { echo "::error::$1"; exit 1; }

key="$APPLICATION/$LABEL.zip"
aws s3 cp "$1" "s3://$BUCKET/$key"
aws elasticbeanstalk create-application-version --application-name "$APPLICATION" \
  --version-label "$LABEL" --source-bundle "S3Bucket=$BUCKET,S3Key=$key" \
  --description "Images api and web of commit $GITHUB_SHA ($ENV_TAG)"
aws elasticbeanstalk update-environment --environment-name "$BEANSTALK_ENVIRONMENT" \
  --version-label "$LABEL" > /dev/null
# Each wait gives up after about 7 minutes, and two servers are updated one after the other.
for try in 1 2 3; do
  if aws elasticbeanstalk wait environment-updated --environment-names "$BEANSTALK_ENVIRONMENT"; then break; fi
  [ "$try" -lt 3 ] || fail "$BEANSTALK_ENVIRONMENT is still updating after 20 minutes. See its events in the console."
done

# "wait" only says the update ended, not that it worked: check the running version and health.
read -r running health cname < <(aws elasticbeanstalk describe-environments \
  --environment-names "$BEANSTALK_ENVIRONMENT" \
  --query 'Environments[0].[VersionLabel,Health,EndpointURL]' --output text)
echo "Running $running, health $health"
[ "$running" = "$LABEL" ] || fail "Beanstalk rolled back to $running. See its events and logs in the console."

# If the second server fails, the first one keeps the new version and the other the old one.
versions=
for try in 1 2 3 4 5 6; do # the health report arrives a few seconds later
  versions=$(aws elasticbeanstalk describe-instances-health --environment-name "$BEANSTALK_ENVIRONMENT" \
    --attribute-names Deployment --query "InstanceHealthList[].[Deployment.VersionLabel || 'unknown']" --output text | xargs -n 1 | sort -u)
  [ "$versions" != "$LABEL" ] || break
  sleep "${CHECK_SECONDS:-10}"
done
if [ -z "$versions" ] || [ "$versions" = unknown ]; then
  echo "::warning::Beanstalk does not say which version each server runs."
elif [ "$versions" != "$LABEL" ]; then
  fail "Not every server runs $LABEL: $(xargs <<< "$versions"). See the events in the console."
fi

answers() { curl -fsS --retry 10 --retry-delay 6 --retry-all-errors "$1"; }
if [ -n "${APP_DOMAIN:-}" ]; then
  site=https://$APP_DOMAIN
  # The API of the server that answers, and its database.
  [[ "$(answers "$site/health/api")" == *'"status":"UP"'* ]] || fail "$site/health/api does not say UP."
else
  # The address of the environment: the Elastic IP, or the load balancer.
  site=http://$cname
  answers "$site/health" > /dev/null
fi
# Through Nginx to the API and the database. With API Gateway, only the gateway may call /api.
api=${API_GATEWAY_URL:-$site}
answers "${api%/}/api/auctions" > /dev/null

# The app works, but the server can still have a problem that the checks above do not see, such as little memory.
# Just after an update the health is often yellow for a moment, so it waits up to two minutes. Then it says why:
# only the console of AWS shows it, and not everybody can open it. It is a warning, not an error.
health_report() {
  aws elasticbeanstalk describe-environment-health --environment-name "$BEANSTALK_ENVIRONMENT" \
    --attribute-names "$1" --query "$1" --output text
}
causes=
for try in {1..12}; do
  health=$(health_report Color) || { health=unknown; break; }
  [ "$health" != Green ] || break
  [ "$try" = 12 ] || sleep "${CHECK_SECONDS:-10}"
done
if [ "$health" != Green ]; then
  [ "$health" = unknown ] || causes=$(health_report Causes | tr '\t' ' ') || causes=
  case "$causes" in ''|None) causes="AWS gives no cause." ;; esac
  echo "::warning::The app answers, but the health of $BEANSTALK_ENVIRONMENT is $health. $causes"
  causes=" $causes"
fi
echo "App on Beanstalk: $site (version \`$LABEL\`, health $health).$causes" >> "$GITHUB_STEP_SUMMARY"
