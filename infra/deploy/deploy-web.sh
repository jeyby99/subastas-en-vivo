#!/usr/bin/env bash
# Deploys one web image on the server, checks its health and rolls back if the check fails.
# GitHub Actions runs it on the EC2 host over SSH:
#   ssh user@host 'bash -s -- <image> <container> <port>' < infra/deploy/deploy-web.sh
set -euo pipefail

IMAGE="${1:?image, for example user/live-auctions-web:sha-1a2b3c4}"
CONTAINER="${2:?container name, for example live-auctions-web-qa}"
PORT="${3:?host port, for example 8091}"
HEALTH_URL="http://127.0.0.1:${PORT}/health"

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
