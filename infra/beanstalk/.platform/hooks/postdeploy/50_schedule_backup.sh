#!/usr/bin/env bash
# Beanstalk runs this on the server, as root, after each deployment. It installs the daily database
# backup (GPW-92) as a systemd timer, at 03:00 in Ecuador (08:00 UTC).
set -euo pipefail

install -m 755 "$(dirname "$0")/../../bin/backup-database.sh" /usr/local/bin/backup-database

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
