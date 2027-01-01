# Technical demo guide

How to show, in under 10 minutes, the containers, the full flow and the rows that each step writes in the database. Sections 1 to 5 are the demo; sections 6 and 7 are extra, for when there is time or a question. Jira: GPW-223. Use it only with the local stack: never open the QA or PROD database for a demo.

## Before the demo

1. Start Docker Desktop. If the stack for development is running, stop it, because it uses the same port: `docker compose -f infra/compose.local.yml down`.
2. From the repository root, start the whole project: `docker compose up --build -d --wait`. The first time takes a few minutes, so do it before the audience arrives. If a step fails, see [Common problems](../../README.md#common-problems).
3. Choose how to run the flow, and open a terminal for the queries and another for the logs:

| Way | What to prepare | Best for |
|---|---|---|
| Web app | <http://localhost:8080> in three separate sessions: a normal window for the seller, a private window for Ana and another browser for Luis | Showing the live prices |
| Postman | Import `docs/api/postman/full-flow.postman_collection.json` and `local.postman_environment.json`, and choose **Live Auctions local** | Showing the requests, the repeated bid and the late bid |
| Insomnia | [`docs/api/insomnia/README.md`](../api/insomnia/README.md), environment **Local**. Skip its `docker compose` command: the stack of step 2 is already running, and two of them cannot share the port | The same as Postman |

Rehearse with the same way that you will use. The queries are the same for the three.

## 1. The containers

```powershell
docker compose ps
curl.exe http://localhost:8081/actuator/health
curl.exe http://localhost:8080/api/auctions
```

| Container | What it does |
|---|---|
| `web` | Nginx. Serves the web app on port 8080 and sends `/api` and `/ws` to the API, so the browser talks to one address |
| `db` | PostgreSQL 17. Keeps the data in the volume `db-data`, so it survives a restart |
| `db-replica` | A copy of `db` that PostgreSQL keeps up to date. The API reads the catalogue, an auction and its bids here (CQRS, GPW-227) |
| `cache` | Valkey. Keeps the answers of those queries for 30 seconds at most, and the counters of the request limits (GPW-148, GPW-150) |
| `mongo` | MongoDB. The audit trail: a copy of the story of each auction, to read it in order (GPW-149). Only in the local stack |
| `notifications` | A Node server. The API calls it with gRPC when an auction closes, and it writes the notices in its log (GPW-157) |
| `api` | Spring Boot. REST under `/api`, live prices under `/ws`, and the scheduler that closes auctions. Flyway creates the tables when it starts |

All of them must be `Up`, and `healthy` except `notifications`, which has no health check. The first address answers `"status":"UP"`, and the second returns the auctions through Nginx: the same path as the web app. On a new database it returns `[]`, which is correct: there are no auctions yet.

## 2. A read-only window on the database

This session cannot change anything: PostgreSQL rejects every `INSERT`, `UPDATE` or `DELETE`. It asks for no password.

```powershell
docker compose exec -e PGOPTIONS="-c default_transaction_read_only=on -c timezone=America/Guayaquil" db psql -U live_auctions
```

## 3. The flow, step by step

Do one step, then paste its query.

- **Web app:** create the three accounts with **Crear cuenta**. The seller publishes with **Publicar artículo** and a closing time 4 minutes ahead. Ana and Luis open the auction and bid in turns: each sees the new price without reloading.
- **Postman:** run one folder at a time. The auction closes 75 seconds after it is published: to explain without hurry, change `75` to `240` in the script of **The seller publishes an auction**.

### Accounts and sign-in: `users` and `user_roles`

Three rows. The password is stored as a BCrypt hash, never as text.

```sql
SELECT u.created_at::time(0) AS at, u.display_name, string_agg(r.role, ', ' ORDER BY r.role) AS roles, left(u.password_hash, 7) || '...' AS stored_password
FROM users u JOIN user_roles r ON r.user_id = u.id
GROUP BY u.id ORDER BY u.created_at DESC LIMIT 3;
```

### Publish the auction: `items` and `auctions`

One row in each table, `OPEN`, with no bids and version 1.

```sql
SELECT i.title, i.starting_price, a.status, a.current_price, a.bid_count, a.version, a.closes_at::time(0) AS closes
FROM auctions a JOIN items i ON i.id = a.item_id ORDER BY a.created_at DESC LIMIT 1;
```

### Bidding: `bids`

One row for each accepted bid. Postman leaves two rows although it sends three requests: the repeated bid has the same `Idempotency-Key`, so it creates nothing. Run the query of the auction again: the price, the count and the version changed in the same transaction.

```sql
SELECT b.created_at::time(3) AS at, u.display_name AS bidder, b.amount, b.status, left(b.idempotency_key, 8) AS key
FROM bids b JOIN users u ON u.id = b.user_id
WHERE b.auction_id = (SELECT id FROM auctions ORDER BY created_at DESC LIMIT 1) ORDER BY b.created_at;
```

### A rejected bid: `rejected_bids`

A bid that breaks a rule is not in `bids`. It leaves one row here, with the amount and the reason (GPW-80).

- **Postman:** the last bid of the flow, after the closing, leaves `AUCTION_CLOSED`. Run this query at the end.
- **Web app:** the form does not send a bid below the minimum. To see `BID_TOO_LOW`, Ana and Luis press the button with the same amount at the same moment: one bid is accepted and the other is not.

```sql
SELECT r.created_at::time(3) AS at, u.display_name AS bidder, r.amount, r.reason
FROM rejected_bids r JOIN users u ON u.id = r.user_id
WHERE r.auction_id = (SELECT id FROM auctions ORDER BY created_at DESC LIMIT 1) ORDER BY r.created_at;
```

### Closing: the winner

Nobody calls an endpoint: the server closes the auction within 2 seconds of its time. Run the query of the bids again: the highest is `WON` and the rest are `LOST`.

```sql
SELECT a.status, a.outcome, w.display_name AS winner, b.amount AS final_price
FROM auctions a LEFT JOIN bids b ON b.id = a.winner_bid_id LEFT JOIN users w ON w.id = b.user_id
ORDER BY a.created_at DESC LIMIT 1;
```

### Payment: `payment_attempts` and `provider_events`

With no Stripe keys, both tables are empty and `outcome` stays `PENDING`: say so in the demo. With Stripe in test mode ([`apps/api/README.md`](../../apps/api/README.md)) there is one attempt, one event from Stripe, and the outcome is `SOLD`.

```sql
SELECT attempt_number, status, amount, currency, created_at::time(0) AS at FROM payment_attempts ORDER BY created_at DESC LIMIT 1;
SELECT type, received_at::time(0) AS at FROM provider_events ORDER BY received_at DESC LIMIT 3;
```

With a declined card, the attempt is `FAILED` and the winner has 24 hours to pay with another one (GPW-85). For more queries about one auction, see [`audit-queries.md`](../quality/audit-queries.md).

## 4. Two databases: one writes, the other reads

The same bids are in the copy, and the copy accepts no changes: `is_a_copy` says `t`.

```powershell
docker compose exec db-replica psql -U live_auctions -c "SELECT pg_is_in_recovery() AS is_a_copy, count(*) AS bids FROM bids"
curl.exe -s -o NUL -D - "http://localhost:8081/api/auctions?q=demo" | Select-String x-read-source
```

The header `X-Read-Source` says who answered: `replica`. The command searches a text because those answers are never in the cache; without `?q=demo` the second time says `cache`. In the 5 seconds after a bid it says `primary`, because the copy may not have it yet.

Now stop the copy with `docker compose stop db-replica` and repeat the second command. It says `primary`, and bidding still works. The first request after the stop takes from one to three seconds: the API is looking for the copy, the demo has not failed. Start it with `docker compose start db-replica`: the API uses the copy again in about 30 seconds.

## 5. The cache

Run the first command twice: it says `replica` and then `cache`. The second command shows the keys.

```powershell
curl.exe -s -o NUL -D - http://localhost:8081/api/auctions | Select-String x-read-source
docker compose exec cache valkey-cli --scan --pattern "live-auctions:*"
docker compose exec cache valkey-cli ttl live-auctions:lists
```

| Key | What it has |
|---|---|
| `live-auctions:lists` | The lists of the catalogue, one field for each filter |
| `live-auctions:auction:<id>` | One auction and its bids. It appears when somebody opens the auction |
| `live-auctions:count:...` | The counters of the request limits. Some have an address: do not project them in a real environment |

The last command says how many seconds the lists have left. Place a bid and read the list again: it says `primary`, because the bid deleted the old answer. Nobody sees an old price.

To show that nothing depends on the cache, use `docker compose stop cache`: bidding still works and the header says `primary`. Start it with `docker compose start cache`; the API uses it again in about 30 seconds.

## 6. Extra: the story of an auction, outside PostgreSQL

### The audit trail: MongoDB

The last auction from start to end, also with the rejected bids. It has ids, never names or e-mails.

```powershell
docker compose exec mongo mongosh --quiet live_auctions --eval "const last = db.audit_events.find({type: 'AUCTION_PUBLISHED'}).sort({at: -1}).next(); db.audit_events.find({auctionId: last.auctionId}).sort({at: 1, version: 1, _id: 1}).forEach(e => print(e.at.toISOString(), e.type, JSON.stringify(e.detail)))"
```

It is a copy for reading: PostgreSQL has the record that counts. With `docker compose stop mongo`, bids and closes still work, but the events of that time do not come back.

### The notices of a close: gRPC

```powershell
docker compose logs --tail 5 notifications
```

One line for the seller and another for the winner, or only the one of the seller if nobody bid. Nothing is sent to anybody.

### The result for a partner system: SOAP

Open <http://localhost:8081/api/soap/auctions.wsdl> to show the contract. To show an answer, run these folders of the collection `live-auctions.postman_collection.json` in order: **1. Accounts**, **4. Closed auction** and **7. Auction result over SOAP**. It takes about a minute, because the second one waits for its auction to close. Alone, the last folder fails: it has no auction to ask for.

### What needs something more

These parts are off by default. Prepare them before the demo and follow their guide:

| Part | How to start it | Guide |
|---|---|---|
| E-mails of a closed auction, with n8n | Two lines in `.env` and the profile `automation` | [`infra/n8n/README.md`](../../infra/n8n/README.md) |
| Sign-in of the staff, with Keycloak | Two passwords and the issuer in `.env`, and the profile `staff` | [`infra/keycloak/README.md`](../../infra/keycloak/README.md) |
| Search by meaning and assistant | A free Google Gemini key in `.env` and the profile `assistant` | [`infra/README.md`](../../infra/README.md#on-your-machine) |

## 7. Extra: the logs

### The API: a failed sign-in

The API writes no line for a normal request, only a count of the queries of each database every minute. It does write one for a failed sign-in, a denied request or a request over the limit (GPW-127). Follow its log and sign in once with a wrong password:

```powershell
docker compose logs -f --tail 0 api
```

The line says `Security event SIGN_IN_FAILED`, without the e-mail or the password. On your computer the log is plain text; in QA and PROD each line is JSON and has the request ID that the client receives in the `X-Request-Id` header. Do it only once: five failed attempts block that e-mail for 15 minutes.

### The database: the inserts, live

The `INSERT` statements are shown from PostgreSQL. Turn this on **after** the users are registered, because the log also shows the values, such as e-mails.

```powershell
docker compose exec db psql -U live_auctions -c "ALTER SYSTEM SET log_statement = 'mod'" -c "SELECT pg_reload_conf()"
docker compose logs -f --tail 0 db
```

Publish and bid again: each bid appears as `insert into bids ...` followed by `update auctions ...`. To turn it off, use `ALTER SYSTEM RESET log_statement` in the first command.

## 8. Finish

`docker compose down` stops the containers and keeps the data; add `-v` to delete the data too. Do not add it before the demo ends: the rows are the evidence.
