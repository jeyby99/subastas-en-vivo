#!/bin/sh
# Entry point of the certbot container (GPW-121). Gets the Let's Encrypt certificate of TLS_DOMAIN
# (the Beanstalk host name of the environment) and renews it, with the HTTP-01 challenge: certbot
# writes a file under /var/www/acme and the edge container serves it on port 80.
#
# "certonly --keep-until-expiring" does both jobs: it issues the certificate the first time and
# afterwards renews it only when less than 30 days are left. The certificate lives in the volume
# "letsencrypt", so a new version of the app keeps it; a new instance gets a new one by itself.
# The project accepted the Let's Encrypt Subscriber Agreement; no e-mail address is registered.
set -u
trap 'exit 0' TERM INT

# "sleep & wait" lets "docker stop" end the container at once instead of after the timeout.
pause() { sleep "$1" & wait $!; }

if [ -z "${TLS_DOMAIN:-}" ]; then
  echo "certbot: TLS_DOMAIN is not set, no certificate"
  while :; do pause 86400; done
fi

# Give the edge container time to answer on port 80.
pause 30
while :; do
  if certbot certonly --webroot --webroot-path /var/www/acme --domain "$TLS_DOMAIN" \
      --non-interactive --agree-tos --register-unsafely-without-email --keep-until-expiring; then
    pause 43200 # 12 hours
  else
    # Let's Encrypt allows 5 failed validations per host name and hour.
    pause 3600
  fi
done
