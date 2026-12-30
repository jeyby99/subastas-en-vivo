# Technical demo guide

How to show, in under 10 minutes, the containers, the full flow and the rows that each step writes in the database. Jira: GPW-223. Use it only with the local stack: never open the QA or PROD database for a demo.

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
| `api` | Spring Boot. REST under `/api`, live prices under `/ws`, and the scheduler that closes auctions. Flyway creates the tables when it starts |

The four must say `healthy`. The first address answers `"status":"UP"`, and the second returns the auctions through Nginx: the same path as the web app. On a new database it returns `[]`, which is correct: there are no auctions yet.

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
curl.exe -s -o NUL -D - http://localhost:8081/api/auctions | Select-String x-read-source
```

The header `X-Read-Source` says which database answered: `replica`. Now stop the copy with `docker compose stop db-replica` and repeat the second command. It says `primary`, and bidding still works. The first request after the stop takes about 3 seconds: the API is looking for the copy, the demo has not failed. Start it with `docker compose start db-replica`: the API uses the copy again in about 30 seconds.

## 5. The logs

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

## 6. Finish

`docker compose down` stops the containers and keeps the data; add `-v` to delete the data too. Do not add it before the demo ends: the rows are the evidence.

The cache is not part of this guide yet: its keys are added when GPW-148 is ready.
