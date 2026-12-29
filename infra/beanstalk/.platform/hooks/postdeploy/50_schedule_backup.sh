#!/usr/bin/env bash
# Beanstalk runs this on the server, as root, after each deployment. It installs the daily database
# backup (GPW-92) as a systemd timer, at 03:00 in Ecuador (08:00 UTC), and the tools that move the data
# to a managed database (GPW-200).
set -euo pipefail

bin=$(dirname "$0")/../../bin
for name in backup-database restore-database count-rows; do
  install -m 755 "$bin/$name.sh" "/usr/local/bin/$name"
done
install -m 644 "$bin/database-client.sh" /usr/local/bin/database-client.sh

cat > /etc/systemd/system/backup-database.service <<'UNIT'
[Unit]
Description=Backup of the Live Auctions database to S3

[Service]
Type=oneshot
ExecStart=/usr/local/bin/backup-database
UNIT

cat > /etc/systemd/system/backup-database.timer <<'UNIT'
[Unit]
Description=Daily backup of the Live Auctions database

[Timer]
OnCalendar=*-*-* 08:00:00 UTC
# If the server was off at that time, the backup runs when it starts again.
Persistent=true

[Install]
WantedBy=timers.target
UNIT

systemctl daemon-reload
systemctl enable --now backup-database.timer
