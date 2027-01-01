# n8n: the e-mails of a closed auction

When an auction closes, the API calls a workflow of [n8n](https://n8n.io). The workflow writes one e-mail to the seller and, if there were bids, one to the provisional winner. If the charge of the winner is declined, it writes to them again, with the time they have to pay with another card (GPW-85). Spec: [GPW-154](../../docs/specs/GPW-154-n8n-emails.md).

**Only for your computer, and no e-mail leaves it.** The platform does not verify the addresses of its users, so the messages go to [Mailpit](https://mailpit.axllent.org), a mailbox for tests. QA and PROD do not have n8n.

## Start it

1. Write these two lines in the `.env` file next to `compose.yaml`. Git ignores that file. The token is a value that you make up: use only letters and digits, for example the result of `openssl rand -hex 16`.

   ```
   APP_N8N_WEBHOOK_URL=http://n8n:5678/webhook/auction-closed
   APP_N8N_WEBHOOK_TOKEN=<your token>
   ```

   The first line turns the calls of the API on. A profile of Compose starts services, but it does not change the variables of the API.

2. With Docker running, from the root of the repository:

   ```bash
   docker compose --profile automation up --build
   ```

n8n takes about half a minute to start. Stop everything with `docker compose --profile automation down`. Without the profile and the two lines, the stack works as before.

| Page | What it shows |
|---|---|
| http://localhost:8025 | Mailpit: every e-mail that the workflow sent |
| http://localhost:5678 | n8n: the workflow and its runs. `N8N_PORT` and `MAILPIT_PORT` change the ports |

The first time, n8n asks for a name, an e-mail and a password. That account is only in the Docker volume of your computer, and the workflow works without it.

## See it work

1. In the web app, publish an auction that closes in two minutes. With another account, place a bid.
2. When it closes, open Mailpit: there are two messages. An auction without bids sends one.
3. In n8n, open the workflow **Auction closed: send the e-mails** and its **Executions** tab: each run shows its steps and its result.

## What it does

| Step | Why |
|---|---|
| **Auction closed** | The webhook. It answers `403` without the token in the header `X-Webhook-Token`. The body is as in [`example-call.json`](example-call.json), or [`example-decline.json`](example-decline.json) for a declined charge |
| **Only the first time of each call** | The API tries up to three times, so the same call can arrive twice |
| **Which messages?** | Chooses the messages |
| **All the messages**, **Send the messages** | One step sends them all. If one fails, the other one goes out, and the run ends with an error |

- **An e-mail that fails is not sent again.** The call is already marked as seen, so repeating it does nothing. The run shows the error.
- **Do not turn on *Retry On Fail* in the step that sends.** It would repeat both messages, also the one that worked.
- **The data of the runs has names and e-mails.** n8n deletes it after 7 days. To delete everything now: `docker compose --profile automation down`, and then `docker volume rm` with the name that ends in `n8n-data`.

## Change the workflow

The file [`auction-closed.json`](auction-closed.json) replaces the workflow of n8n at every start. What you change in the editor and do not save in the file is lost.

1. Change it in the editor, publish it and try it.
2. In the menu **...** of the workflow choose **Export JSON** (and **Skip** if n8n offers its connector), and replace `auction-closed.json` with that file.
3. Run the check.

## Check it

```bash
bash infra/n8n/check.sh
```

It starts another n8n and another Mailpit with a random token, calls the workflow, reads the messages and removes them. It takes about two minutes, and it needs Docker and Python 3. The pipeline runs it in `api-integration.yml`.

## Common problems

| Problem | Fix |
|---|---|
| `APP_N8N_WEBHOOK_TOKEN is missing` in the log of `n8n` | Write the two lines in the `.env` file and start it again |
| The auction closes and there are no messages | The API needs `APP_N8N_WEBHOOK_URL` when it starts. After changing `.env`, run the command of step 2 again |
| `No e-mails for the close of auction ...` or `No e-mail for the declined charge ...` in the log of the API | n8n did not take the call after three attempts. `HTTP 403`: the two services have different tokens, so start both again. `HTTP 404`: the address is not the one above. `ConnectException` or `HttpTimeoutException`: n8n is stopped, still starting or busy |
| The API runs outside Docker | Use `http://localhost:5678/webhook/auction-closed` as the address |
| `address already in use` for 5678 or 8025 | Set `N8N_PORT` or `MAILPIT_PORT` to another port |
| n8n stops without an error | It has a limit of 1 GB of memory. Give more memory to Docker Desktop |
