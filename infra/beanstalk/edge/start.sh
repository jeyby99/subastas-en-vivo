#!/bin/sh
# Entry point of the edge container (GPW-121). Writes the Nginx configuration and starts Nginx.
#
# Port 80 always answers. Port 443 (HTTPS) and the redirect from http:// to https:// are turned on
# only when the environment property TLS_DOMAIN is set and its Let's Encrypt certificate exists:
# the certbot container issues it a few seconds after the first start, so this script checks every
# five minutes and reloads Nginx when the certificate appears or is renewed.
set -eu

DOMAIN=${TLS_DOMAIN:-}
CERT=/etc/letsencrypt/live/$DOMAIN/fullchain.pem
CONF=/etc/nginx/conf.d

# Modification time of the certificate, or "none". -L follows the symlink that certbot moves on renewal.
cert_stamp() {
  if [ -n "$DOMAIN" ]; then stat -L -c %Y "$CERT" 2>/dev/null || echo none; else echo none; fi
}

# Only TLS_DOMAIN, REDIRECT_HOST and BLOCK_DOCS are replaced; Nginx variables such as $host are kept.
# shellcheck disable=SC2016 # the single quotes are meant: envsubst reads the names itself
render() {
  rm -f "$CONF"/*.conf
  if [ "$(cert_stamp)" = none ]; then REDIRECT_HOST=; else REDIRECT_HOST=$DOMAIN; fi
  if [ -n "$DOMAIN" ]; then BLOCK_DOCS=1; else BLOCK_DOCS=0; fi
  export TLS_DOMAIN="$DOMAIN" REDIRECT_HOST BLOCK_DOCS
  envsubst '${REDIRECT_HOST} ${BLOCK_DOCS}' < /edge/http.conf.template > "$CONF/http.conf"
  if [ -n "$REDIRECT_HOST" ]; then
    envsubst '${TLS_DOMAIN}' < /edge/https.conf.template > "$CONF/https.conf"
  fi
}

render
if [ -n "$DOMAIN" ]; then
  seen=$(cert_stamp)
  echo "edge: TLS_DOMAIN=$DOMAIN, certificate: $seen"
  (
    while sleep 300; do
      now=$(cert_stamp)
      if [ "$now" != none ] && [ "$now" != "$seen" ]; then
        render
        # A configuration that does not load leaves the previous one running.
        nginx -s reload && seen=$now && echo "edge: HTTPS on with the certificate of $DOMAIN"
      fi
    done
  ) &
else
  echo "edge: TLS_DOMAIN is not set, HTTP only"
fi

exec nginx -g 'daemon off;'
