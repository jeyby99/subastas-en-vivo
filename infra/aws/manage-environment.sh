#!/usr/bin/env bash
# Creates or deletes the AWS part of one Live Auctions environment (GPW-113) around the server that
# already runs it, so the lab budget is spent only while the environment is needed.
#
#   create: CloudFormation stack live-auctions-<env> from live-auctions-environment.yaml with
#           ExistingInstanceId (load balancer, API Gateway, security groups; no new server), adds the
#           stack's security group to the server, runs bootstrap-al2023.sh on it over SSH (Compose
#           stack with two API replicas) and checks the web app and the API through the new URLs.
#   delete: takes the stack's security group off the server and deletes the stack. The server and
#           its containers keep running, and the server's other security groups are never changed.
#
# The GitHub Actions workflow .github/workflows/aws-environment.yml runs it. It also works from a
# computer with the AWS CLI, ssh and curl:
#
#   bash infra/aws/manage-environment.sh create qa      # or: delete qa, create prod, delete prod
#
# Environment variables:
#   AWS_ACCESS_KEY_ID, AWS_SECRET_ACCESS_KEY, AWS_SESSION_TOKEN   lab credentials (or an AWS profile)
#   AWS_REGION            default us-east-1
#   EC2_HOST              public IP or DNS name of the server (create; finds the instance)
#   INSTANCE_ID           optional, the server's instance ID instead of looking it up from EC2_HOST
#   EC2_USER, SSH_KEY_FILE   SSH user and private key file of the server (create)
#   DOCKERHUB_USERNAME    Docker Hub user of the images (create)
#   GIT_REF               commit, branch or tag the server downloads the Compose file from (default dev)
#   GITHUB_REPOSITORY     default jeyby99/subastas-en-vivo
#   OUTPUT_FILE           optional; KEY=VALUE lines with the URLs are appended to it (GITHUB_OUTPUT)
set -euo pipefail

ACTION="${1:-}"
ENV_NAME="${2:-}"
case "$ACTION" in create|delete) ;; *) echo "Usage: $0 create|delete qa|prod" >&2; exit 2 ;; esac
case "$ENV_NAME" in qa|prod) ;; *) echo "Usage: $0 create|delete qa|prod" >&2; exit 2 ;; esac

export AWS_REGION="${AWS_REGION:-us-east-1}"
export AWS_DEFAULT_REGION="$AWS_REGION"
export AWS_PAGER=""
STACK="live-auctions-${ENV_NAME}"
HERE="$(cd "$(dirname "$0")" && pwd)"
TEMPLATE="${HERE}/live-auctions-environment.yaml"
BOOTSTRAP="${HERE}/bootstrap-al2023.sh"
REPOSITORY="${GITHUB_REPOSITORY:-jeyby99/subastas-en-vivo}"
GIT_REF="${GIT_REF:-dev}"

log() { echo "[aws-environment $(date -u +%H:%M:%S)] $*"; }
fail() { echo "::error::$*" >&2; exit 1; }

# Status of the stack, or NONE when it does not exist.
stack_status() {
  aws cloudformation describe-stacks --stack-name "$STACK" \
    --query 'Stacks[0].StackStatus' --output text 2>/dev/null || echo NONE
}

stack_output() {
  aws cloudformation describe-stacks --stack-name "$STACK" \
    --query "Stacks[0].Outputs[?OutputKey=='$1'].OutputValue" --output text
}

show_failed_events() {
  aws cloudformation describe-stack-events --stack-name "$STACK" \
    --query "StackEvents[?contains(ResourceStatus, 'FAILED')].[LogicalResourceId, ResourceStatusReason]" \
    --output text 2>/dev/null | head -10 || true
}

# Security groups of the server, one per line.
instance_groups() {
  aws ec2 describe-instances --instance-ids "$1" \
    --query 'Reservations[0].Instances[0].SecurityGroups[].GroupId' --output text | tr '\t' '\n' | sed '/^$/d'
}

find_instance() {
  if [ -n "${INSTANCE_ID:-}" ]; then
    echo "$INSTANCE_ID"
    return
  fi
  [ -n "${EC2_HOST:-}" ] || fail "Set EC2_HOST (or INSTANCE_ID) to find the server."
  local ip="$EC2_HOST" ids
  if ! [[ "$ip" =~ ^[0-9]+(\.[0-9]+){3}$ ]]; then
    ip="$(getent ahostsv4 "$EC2_HOST" | awk 'NR == 1 { print $1 }')"
    [ -n "$ip" ] || fail "Cannot resolve EC2_HOST ($EC2_HOST)."
  fi
  ids="$(aws ec2 describe-instances \
    --filters "Name=ip-address,Values=${ip}" "Name=instance-state-name,Values=pending,running,stopping,stopped" \
    --query 'Reservations[].Instances[].InstanceId' --output text)"
  case "$(wc -w <<<"$ids")" in
    1) echo "$ids" ;;
    0) fail "No instance in ${AWS_REGION} has the public IP of EC2_HOST. Is it the lab's account and region?" ;;
    *) fail "More than one instance has the public IP of EC2_HOST: $ids. Set INSTANCE_ID." ;;
  esac
}

# Waits until URL answers 200, up to about 6 minutes.
wait_for() {
  local url="$1" what="$2"
  for _ in $(seq 1 36); do
    if curl -fsS -o /dev/null --max-time 10 "$url"; then
      log "$what answers: $url"
      return 0
    fi
    sleep 10
  done
  return 1
}

create() {
  [ -n "${DOCKERHUB_USERNAME:-}" ] || fail "Set DOCKERHUB_USERNAME."
  if [ -z "${EC2_USER:-}" ] || [ -z "${SSH_KEY_FILE:-}" ] || [ -z "${EC2_HOST:-}" ]; then
    fail "Set EC2_HOST, EC2_USER and SSH_KEY_FILE: the server is set up over SSH."
  fi

  local instance vpc subnet zone other_subnet
  instance="$(find_instance)"
  read -r vpc subnet zone < <(aws ec2 describe-instances --instance-ids "$instance" \
    --query 'Reservations[0].Instances[0].[VpcId, SubnetId, Placement.AvailabilityZone]' --output text)
  # The load balancer needs two subnets in different Availability Zones, one of them the server's.
  other_subnet="$(aws ec2 describe-subnets --filters "Name=vpc-id,Values=${vpc}" \
    --query "Subnets[?AvailabilityZone != '${zone}' && MapPublicIpOnLaunch].SubnetId" --output text \
    | tr '\t' '\n' | sed '/^$/d' | sort | head -1)"
  [ -n "$other_subnet" ] || fail "VPC $vpc has no public subnet outside $zone for the load balancer."
  log "Server $instance in $zone ($vpc). Load balancer subnets: $subnet, $other_subnet"

  # A stack whose first creation failed cannot be updated; CloudFormation must delete it first.
  if [ "$(stack_status)" = ROLLBACK_COMPLETE ]; then
    log "Deleting $STACK, left over from a failed creation"
    aws cloudformation delete-stack --stack-name "$STACK"
    aws cloudformation wait stack-delete-complete --stack-name "$STACK"
  fi

  log "Creating or updating the stack $STACK (about 5 minutes the first time)"
  if ! aws cloudformation deploy \
      --stack-name "$STACK" \
      --template-file "$TEMPLATE" \
      --no-fail-on-empty-changeset \
      --tags Project=live-auctions "Environment=${ENV_NAME}" \
      --parameter-overrides \
        "EnvironmentName=${ENV_NAME}" \
        "DockerHubUsername=${DOCKERHUB_USERNAME}" \
        "VpcId=${vpc}" \
        "SubnetIds=${subnet},${other_subnet}" \
        "ExistingInstanceId=${instance}" \
        "GitHubRepository=${REPOSITORY}" \
        "GitRef=${GIT_REF}"; then
    show_failed_events
    fail "The stack $STACK was not created. Its failed events are above."
  fi

  local group cors api_url lb_url
  group="$(stack_output InstanceSecurityGroup)"
  cors="$(stack_output CorsOrigins)"
  api_url="$(stack_output ApiGatewayUrl)"
  lb_url="$(stack_output LoadBalancerUrl)"

  # Add the stack's group next to the groups the server already has (they are kept as they are).
  local current
  current="$(instance_groups "$instance")"
  if grep -qx "$group" <<<"$current"; then
    log "Security group $group is already on the server"
  else
    log "Adding security group $group to the server"
    # shellcheck disable=SC2086 # one argument per group ID
    aws ec2 modify-instance-attribute --instance-id "$instance" --groups $current "$group"
  fi

  # Same Compose version as the server already has, so other containers on it are not affected.
  log "Setting up the Compose stack on the server (bootstrap-al2023.sh)"
  ssh -i "$SSH_KEY_FILE" -o BatchMode=yes -o StrictHostKeyChecking=accept-new "${EC2_USER}@${EC2_HOST}" \
    "v=\$(docker compose version --short 2>/dev/null || true); sudo env COMPOSE_VERSION=\"\${v:+v\$v}\" bash -s -- \
      --env '${ENV_NAME}' --repo '${REPOSITORY}' --ref '${GIT_REF}' \
      --dockerhub-user '${DOCKERHUB_USERNAME}' --cors-origins '${cors}'" < "$BOOTSTRAP"

  if [ -n "${OUTPUT_FILE:-}" ]; then
    {
      echo "api_gateway_url=${api_url}"
      echo "load_balancer_url=${lb_url}"
      echo "instance_id=${instance}"
    } >> "$OUTPUT_FILE"
  fi

  log "Waiting for the load balancer and API Gateway to reach the containers"
  local ok=true
  wait_for "${lb_url}/health" "Web app through the load balancer" || ok=false
  wait_for "${api_url}/actuator/health" "API through API Gateway" || ok=false
  if [ "$ok" != true ]; then
    aws elbv2 describe-target-health --target-group-arn "$(aws elbv2 describe-target-groups \
      --names "live-auctions-${ENV_NAME}-api" --query 'TargetGroups[0].TargetGroupArn' --output text)" \
      --query 'TargetHealthDescriptions[].[Target.Port, TargetHealth.State, TargetHealth.Description]' \
      --output text || true
    fail "The stack exists, but the web app or the API does not answer through it. See infra/aws/README.md (Check an environment)."
  fi

  log "Done. API Gateway: ${api_url}   Load balancer: ${lb_url}"
}

delete() {
  local status
  status="$(stack_status)"
  if [ "$status" = NONE ]; then
    log "There is no stack $STACK: nothing to delete"
    return
  fi

  local group instance
  group="$(stack_output InstanceSecurityGroup || true)"
  instance="$(stack_output InstanceId || true)"
  if [ -n "$group" ] && [ "$group" != None ] && [ -n "$instance" ] && [ "$instance" != None ]; then
    local current remaining
    current="$(instance_groups "$instance" || true)"
    if grep -qx "$group" <<<"$current"; then
      remaining="$(grep -vx "$group" <<<"$current" || true)"
      [ -n "$remaining" ] || fail "Security group $group is the only one on $instance; give the server another group first."
      log "Taking security group $group off the server $instance"
      # shellcheck disable=SC2086 # one argument per group ID
      aws ec2 modify-instance-attribute --instance-id "$instance" --groups $remaining
    fi
  fi

  log "Deleting the stack $STACK (load balancer, API Gateway, security groups)"
  aws cloudformation delete-stack --stack-name "$STACK"
  if ! aws cloudformation wait stack-delete-complete --stack-name "$STACK"; then
    show_failed_events
    fail "The stack $STACK was not deleted. Its failed events are above; delete what is left in the console."
  fi

  local left
  left="$(aws elbv2 describe-load-balancers --names "$STACK" --query 'LoadBalancers[].LoadBalancerArn' \
    --output text 2>/dev/null || true)"
  left+="$(aws apigatewayv2 get-apis --query "Items[?Name=='${STACK}'].ApiId" --output text 2>/dev/null || true)"
  [ -z "${left//[[:space:]]/}" ] || fail "Something named $STACK is still there: $left"
  log "Done. Nothing of $STACK is left; the server keeps running."
}

"$ACTION"
