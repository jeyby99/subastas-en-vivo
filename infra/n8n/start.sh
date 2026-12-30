#!/bin/sh
# Starts n8n with auction-closed.json ready to work, without any step in the editor (GPW-154).
# It runs at every start, so the file of the repository replaces what was changed in the editor.
set -eu

if [ -z "${APP_N8N_WEBHOOK_TOKEN:-}" ]; then
  echo "APP_N8N_WEBHOOK_TOKEN is missing. Write it in the .env file next to compose.yaml: see infra/n8n/README.md" >&2
  exit 1
fi

# The two credentials that the workflow uses. n8n saves them encrypted, and this copy is deleted.
credentials=$(mktemp)
node -e '
  const credentials = [
    { id: "auctionClosedToken", name: "Token of the API", type: "httpHeaderAuth",
      data: { name: "X-Webhook-Token", value: process.env.APP_N8N_WEBHOOK_TOKEN } },
    { id: "mailServer", name: "Mail server", type: "smtp",
      data: { host: "mailpit", port: 1025, secure: false, disableStartTls: true, user: "", password: "" } },
  ];
  require("node:fs").writeFileSync(process.argv[1], JSON.stringify(credentials));
' "$credentials"
n8n import:credentials --input="$credentials"
rm "$credentials"

n8n import:workflow --input=/workflow/auction-closed.json
n8n publish:workflow --id=auctionClosedMail
exec n8n
