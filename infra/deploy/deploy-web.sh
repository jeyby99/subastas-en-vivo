#!/usr/bin/env bash
# Deploys one release on the server, checks its health and rolls back if the check fails.
# GitHub Actions runs it on the EC2 host over SSH:
#   ssh user@host 'bash -s -- <image> <container> <port>' < infra/deploy/deploy-web.sh
#
# Two modes, chosen by what the server has:
# - Compose stack (/opt/live-auctions/compose.<env>.yml and <env>.env, written by
#   infra/aws/bootstrap-al2023.sh): sets IMAGE_TAG to the tag of <image>, so the web app and the
#   two API replicas move to the same release, and checks the web app and the API.
# - Otherwise: runs the web image alone as <container> on <port>.
set -euo pipefail

IMAGE="${1:?image, for example user/live-auctions-web:sha-1a2b3c4}"
CONTAINER="${2:?container name, for example live-auctions-web-qa}"
PORT="${3:?host port, for example 8091}"
HEALTH_URL="http://127.0.0.1:${PORT}/health"
APP_DIR="${APP_DIR:-/opt/live-auctions}"
ENV_NAME="${CONTAINER##*-}"                 # live-auctions-web-qa -> qa
COMPOSE_FILE="${APP_DIR}/compose.${ENV_NAME}.yml"
ENV_FILE="${APP_DIR}/${ENV_NAME}.env"       # mode 600, owned by root: read it with sudo

start_container() {
  docker run -d --name "$CONTAINER" \
    --restart unless-stopped \
    -p "${PORT}:8080" \
    --memory 128m \
    --cap-drop ALL \
    --security-opt no-new-privileges \
    "$1" >/dev/null
}

wait_until_healthy() {
  for _ in $(seq 1 15); do
    if curl -fsS "$HEALTH_URL" >/dev/null 2>&1; then
      return 0
    fi
    sleep 2
  done
  return 1
}

# Compose mode: the web app answers /health and, through its /api proxy, the API answers with the
# auction list (API replicas and PostgreSQL up). The API can take a minute to start.
compose_healthy() {
  wait_until_healthy || return 1
  for _ in $(seq 1 30); do
    if curl -fsS "http://127.0.0.1:${PORT}/api/auctions" >/dev/null 2>&1; then
      return 0
    fi
    sleep 4
  done
  return 1
}

set_image_tag() {
  if sudo grep -q '^IMAGE_TAG=' "$ENV_FILE"; then
    sudo sed -i "s|^IMAGE_TAG=.*|IMAGE_TAG=$1|" "$ENV_FILE"
  else
    printf 'IMAGE_TAG=%s\n' "$1" | sudo tee -a "$ENV_FILE" >/dev/null
  fi
}

deploy_compose() {
  local tag="${IMAGE##*:}" previous_tag
  local compose=(sudo docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE")
  previous_tag="$(sudo grep '^IMAGE_TAG=' "$ENV_FILE" | cut -d= -f2- || true)"
  echo "Compose stack ${COMPOSE_FILE}"
  echo "Current release: ${previous_tag:-qa/prod default}"
  echo "New release:     $tag"

  set_image_tag "$tag"
  # pull first: if an image of this release is missing, nothing running is touched.
  if ! "${compose[@]}" pull; then
    echo "::error::The images of release $tag could not be pulled; the running release is unchanged."
    set_image_tag "$previous_tag"
    exit 1
  fi
  if "${compose[@]}" up -d && compose_healthy; then
    echo "Deployed release $tag: web app and API answer on port $PORT."
    sudo docker image prune -f >/dev/null
    exit 0
  fi

  echo "::error::Release $tag failed the health check on port $PORT. Last log lines:"
  "${compose[@]}" logs --tail 20 web api 2>&1 || true
  if [ -n "$previous_tag" ] && [ "$previous_tag" != "$tag" ]; then
    echo "Rolling back to $previous_tag"
    set_image_tag "$previous_tag"
    if "${compose[@]}" up -d && compose_healthy; then
      echo "::warning::Rollback done: release $previous_tag is serving again."
    else
      echo "::error::Rollback failed: release $previous_tag is not healthy either."
    fi
  fi
  exit 1
}

if [ -f "$COMPOSE_FILE" ] && sudo -n test -f "$ENV_FILE" 2>/dev/null; then
  deploy_compose
fi

previous_image="$(docker inspect --format '{{.Config.Image}}' "$CONTAINER" 2>/dev/null || true)"
echo "Current image: ${previous_image:-none}"
echo "New image:     $IMAGE"

docker pull "$IMAGE"
docker rm -f "$CONTAINER" >/dev/null 2>&1 || true
# "if" keeps set -e from stopping the script when the new container cannot even start,
# so the rollback below still runs.
if start_container "$IMAGE" && wait_until_healthy; then
  echo "Deployed $IMAGE on port $PORT: $HEALTH_URL is UP."
  docker image prune -f >/dev/null
  exit 0
fi

echo "::error::$IMAGE failed the health check on $HEALTH_URL. Last log lines:"
docker logs --tail 30 "$CONTAINER" 2>&1 || true
docker rm -f "$CONTAINER" >/dev/null 2>&1 || true

if [ -n "$previous_image" ] && [ "$previous_image" != "$IMAGE" ]; then
  echo "Rolling back to $previous_image"
  if start_container "$previous_image" && wait_until_healthy; then
    echo "::warning::Rollback done: $previous_image is serving again."
  else
    echo "::error::Rollback failed: $previous_image is not healthy either."
  fi
fi
exit 1
