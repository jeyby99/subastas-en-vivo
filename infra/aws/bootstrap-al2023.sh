#!/usr/bin/env bash
# Prepares an Amazon Linux 2023 server for Live Auctions (GPW-113).
#
# 1. Installs Docker, enables it at boot and lets ec2-user run it.
# 2. Installs the Docker Compose plugin (pinned version, checked with its SHA-256).
# 3. Adds a swap file, so PostgreSQL, the API and the web app fit on a small server.
# 4. With --env: downloads infra/compose.<env>.yml to /opt/live-auctions, creates <env>.env with a
#    database password and a token signing key (APP_JWT_SECRET) generated on the server (they never
#    leave it) and starts the stack. It also creates the Swagger UI login (APP_DOCS_*, GPW-132, GPW-167).
#
# The CloudFormation template (live-auctions-environment.yaml) runs it at first boot. On a server
# that already exists, run it by hand; running it again is safe and never changes any secret:
#
#   curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/aws/bootstrap-al2023.sh
#   sudo bash bootstrap-al2023.sh                                   # Docker + Compose only
#   sudo bash bootstrap-al2023.sh --env qa --dockerhub-user <user> \
#        --cors-origins "http://<load-balancer-dns>,https://localhost,app://web"
set -euo pipefail

COMPOSE_VERSION="${COMPOSE_VERSION:-v5.8.1}"
APP_DIR="${APP_DIR:-/opt/live-auctions}"
SWAP_MB="${SWAP_MB:-2048}"
REPO="jeyby99/subastas-en-vivo"
REF="dev"
ENV_NAME=""
DOCKERHUB_USER=""
CORS_ORIGINS=""

usage() {
  sed -n '2,17p' "$0" | sed 's/^# \{0,1\}//'
  exit "${1:-0}"
}

while [ $# -gt 0 ]; do
  case "$1" in
    --env) ENV_NAME="${2:?--env needs qa or prod}"; shift 2 ;;
    --repo) REPO="${2:?--repo needs owner/name}"; shift 2 ;;
    --ref) REF="${2:?--ref needs a branch, tag or commit}"; shift 2 ;;
    --dockerhub-user) DOCKERHUB_USER="${2:?--dockerhub-user needs a value}"; shift 2 ;;
    --cors-origins) CORS_ORIGINS="${2:?--cors-origins needs a value}"; shift 2 ;;
    -h|--help) usage 0 ;;
    *) echo "Unknown option: $1" >&2; usage 1 ;;
  esac
done

log() { echo "[bootstrap $(date -u +%H:%M:%S)] $*"; }

if [ "$(id -u)" -ne 0 ]; then
  echo "Run it as root: sudo bash $0 ..." >&2
  exit 1
fi

case "$ENV_NAME" in
  ""|qa|prod) ;;
  *) echo "--env must be qa or prod" >&2; exit 1 ;;
esac

# Values go into a .env file through sed: refuse characters that would break it.
for value in "$DOCKERHUB_USER" "$CORS_ORIGINS"; do
  case "$value" in
    *'|'*|*'&'*|*\\*|*' '*) echo "Values may not contain spaces, |, & or \\: $value" >&2; exit 1 ;;
  esac
done

install_docker() {
  if ! command -v docker >/dev/null 2>&1; then
    log "Installing Docker"
    dnf install -y docker
  fi
  systemctl enable --now docker
  if id ec2-user >/dev/null 2>&1; then
    usermod -aG docker ec2-user
  fi
  log "$(docker --version)"
}

install_compose() {
  local wanted="${COMPOSE_VERSION#v}"
  if docker compose version --short 2>/dev/null | grep -qx "$wanted"; then
    log "Docker Compose $wanted is already installed"
    return
  fi
  local arch asset url tmp
  arch="$(uname -m)"                       # x86_64 or aarch64, as in the release asset names
  asset="docker-compose-linux-${arch}"
  url="https://github.com/docker/compose/releases/download/${COMPOSE_VERSION}/${asset}"
  tmp="$(mktemp -d)"
  log "Installing Docker Compose ${COMPOSE_VERSION}"
  curl -fsSL --retry 5 -o "${tmp}/${asset}" "$url"
  curl -fsSL --retry 5 -o "${tmp}/${asset}.sha256" "${url}.sha256"
  (cd "$tmp" && sha256sum -c "${asset}.sha256")
  install -D -m 755 "${tmp}/${asset}" /usr/local/lib/docker/cli-plugins/docker-compose
  rm -rf "$tmp"
  log "$(docker compose version)"
}

add_swap() {
  if [ "$SWAP_MB" -le 0 ] || [ -n "$(swapon --show --noheadings)" ]; then
    return
  fi
  log "Adding a ${SWAP_MB} MiB swap file"
  if ! fallocate -l "${SWAP_MB}M" /swapfile 2>/dev/null; then
    dd if=/dev/zero of=/swapfile bs=1M count="$SWAP_MB" status=none
  fi
  chmod 600 /swapfile
  mkswap /swapfile >/dev/null
  swapon /swapfile
  grep -q '^/swapfile ' /etc/fstab || echo '/swapfile none swap defaults 0 0' >> /etc/fstab
}

# set_value KEY VALUE FILE: replaces KEY=... or appends it.
set_value() {
  if grep -q "^$1=" "$3"; then
    sed -i "s|^$1=.*|$1=$2|" "$3"
  else
    printf '%s=%s\n' "$1" "$2" >> "$3"
  fi
}

new_password() {
  head -c 48 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | cut -c1-32
}

# Key that signs the sign-in tokens (APP_JWT_SECRET): 48 random bytes in Base64, one line, no padding.
# The API needs at least 32 bytes. Base64 has no | or &, so set_value can write it.
new_jwt_secret() {
  head -c 48 /dev/urandom | base64 | tr -d '\n'
}

# True when KEY has a value in FILE (blank, or only spaces or a carriage return, counts as empty).
has_value() {
  grep -Eq "^$1=[^[:space:]]" "$2"
}

start_stack() {
  [ -n "$ENV_NAME" ] || { log "No --env given: Docker and Compose are ready, no stack started"; return; }

  local compose_file="compose.${ENV_NAME}.yml"
  local env_file="${ENV_NAME}.env"
  local raw="https://raw.githubusercontent.com/${REPO}/${REF}/infra"

  install -d -m 755 "$APP_DIR"
  cd "$APP_DIR"
  log "Downloading ${compose_file} from ${REPO}@${REF}"
  curl -fsSL --retry 5 -o "$compose_file" "${raw}/${compose_file}"
  curl -fsSL --retry 5 -o "${env_file}.example" "${raw}/${env_file}.example"

  if [ ! -f "$env_file" ]; then
    log "Creating ${APP_DIR}/${env_file} with a new database password"
    install -m 600 "${env_file}.example" "$env_file"
    set_value POSTGRES_PASSWORD "$(new_password)" "$env_file"
  else
    log "Keeping ${APP_DIR}/${env_file} and its database password"
  fi
  # A server set up before this key existed has an empty APP_JWT_SECRET. Create it once and never
  # replace it: a new key would sign everyone out.
  if ! has_value APP_JWT_SECRET "$env_file"; then
    log "Adding a new APP_JWT_SECRET to ${APP_DIR}/${env_file}"
    set_value APP_JWT_SECRET "$(new_jwt_secret)" "$env_file"
  fi
  # Swagger UI at /api/docs, behind its own login (GPW-132, GPW-167). Each server gets its own
  # password, created once and kept like the other secrets. An existing APP_DOCS_ENABLED value is
  # respected, so the docs of one server can still be turned on or off by hand.
  # PROD keeps the docs off until it is served over HTTPS (GPW-121): HTTP Basic over plain HTTP
  # would expose the docs login. Once HTTPS works, set APP_DOCS_ENABLED=true in prod.env.
  if [ "$ENV_NAME" = qa ] || [ "$ENV_NAME" = prod ]; then
    docs_default=true
    if [ "$ENV_NAME" = prod ]; then
      docs_default=false
    fi
    grep -q '^APP_DOCS_ENABLED=' "$env_file" || set_value APP_DOCS_ENABLED "$docs_default" "$env_file"
    has_value APP_DOCS_USER "$env_file" || set_value APP_DOCS_USER docs "$env_file"
    if ! has_value APP_DOCS_PASSWORD "$env_file"; then
      log "Adding a new APP_DOCS_PASSWORD to ${APP_DIR}/${env_file} (sudo grep APP_DOCS_ ${env_file} to read it)"
      set_value APP_DOCS_PASSWORD "$(new_password)" "$env_file"
    fi
  fi
  [ -z "$DOCKERHUB_USER" ] || set_value DOCKERHUB_USERNAME "$DOCKERHUB_USER" "$env_file"
  [ -z "$CORS_ORIGINS" ] || set_value APP_CORS_ALLOWED_ORIGINS "$CORS_ORIGINS" "$env_file"
  chmod 600 "$env_file"

  if ! has_value DOCKERHUB_USERNAME "$env_file"; then
    log "DOCKERHUB_USERNAME is empty in ${env_file}: fill it in and run this script again"
    return
  fi

  # The first CD pipeline deploys the web image alone, as live-auctions-web-<env>, on the same port.
  local old_web="live-auctions-web-${ENV_NAME}"
  if docker ps -a --format '{{.Names}}' | grep -qx "$old_web"; then
    log "Removing the single web container ${old_web}: the Compose stack serves the web app now"
    docker rm -f "$old_web" >/dev/null
  fi

  local compose=(docker compose -f "$compose_file" --env-file "$env_file")
  if "${compose[@]}" pull && "${compose[@]}" up -d; then
    log "Stack ${ENV_NAME} started"
  else
    # Usually the API image of this environment is not on Docker Hub yet (it is pushed when the
    # branch reaches test or main). Serve the web app alone, so the load balancer has a healthy target.
    log "WARNING: the full stack did not start; starting the web app alone"
    "${compose[@]}" up -d --no-deps web || log "WARNING: the web app did not start either"
  fi
  "${compose[@]}" ps
}

install_docker
install_compose
add_swap
start_stack
log "Done"
