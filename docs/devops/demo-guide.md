# Technical demo guide

How to show, in under 10 minutes, the containers, the full flow and the rows that each step writes in the database. Jira: GPW-223. Use it only with the local stack: never open the QA or PROD database for a demo.

## Before the demo

1. Start Docker Desktop and, from the repository root, the local stack: `docker compose -f infra/compose.local.yml up --build -d --wait`. The first time takes a few minutes, so do it before the audience arrives. If a step fails, see [Common problems](../../README.md#common-problems).
2. In Postman, import `docs/api/postman/full-flow.postman_collection.json` and `local.postman_environment.json`, and choose **Live Auctions local**.
3. Open three windows: Postman, a terminal for the queries and a terminal for the logs.

To do it from the screens instead of Postman, start the web app with `VITE_API_MODE=http` ([Run the full stack locally](../../README.md#run-the-full-stack-locally)) and use two browsers, one per buyer.

## 1. The containers

```powershell
docker compose -f infra/compose.local.yml ps
curl.exe http://localhost:8081/actuator/health
```

| Container | What it does |
|---|---|
| `db` | PostgreSQL 17. Keeps the data in the volume `db-data`, so it survives a restart |
| `api` | Spring Boot. REST under `/api`, live prices under `/ws`, and the scheduler that closes auctions. Flyway creates the tables when it starts |

Both must say `healthy`, and the health check answers `"status":"UP"`.

## 2. A read-only window on the database

This session cannot change anything: PostgreSQL rejects every `INSERT`, `UPDATE` or `DELETE`. It asks for no password.

```powershell
docker compose -f infra/compose.local.yml exec -e PGOPTIONS="-c default_transaction_read_only=on -c timezone=America/Guayaquil" db psql -U live_auctions
```

## 3. The flow, step by step

Run the requests of one Postman folder, then paste its query. The auction closes 75 seconds after it is published: to explain without hurry, change `75` to `240` in the script of **The seller publishes an auction**.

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

Two rows, although Postman sent three requests: the repeated bid has the same `Idempotency-Key`, so it creates nothing. Run the query of the auction again: the price, the count and the version changed in the same transaction.

```sql
SELECT b.created_at::time(3) AS at, u.display_name AS bidder, b.amount, b.status, left(b.idempotency_key, 8) AS key
FROM bids b JOIN users u ON u.id = b.user_id
WHERE b.auction_id = (SELECT id FROM auctions ORDER BY created_at DESC LIMIT 1) ORDER BY b.created_at;
```

### Closing: the winner

Nobody calls an endpoint: the server closes the auction within 2 seconds of its time. Run the query of the bids again: one is `WON` and the other `LOST`.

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

## 4. The inserts, live in the log

The API writes a log line only for problems, so the `INSERT` statements are shown from PostgreSQL. Turn this on **after** the users are registered, because the log also shows the values, such as e-mails.

```powershell
docker compose -f infra/compose.local.yml exec db psql -U live_auctions -c "ALTER SYSTEM SET log_statement = 'mod'" -c "SELECT pg_reload_conf()"
docker compose -f infra/compose.local.yml logs -f --tail 0 db
```

Publish and bid again: each request appears as `insert into bids ...` followed by `update auctions ...`. To turn it off, use `ALTER SYSTEM RESET log_statement` in the first command.

## 5. Finish

`docker compose -f infra/compose.local.yml down` stops the containers and keeps the data; add `-v` to delete the data too.

The cache is not part of this guide yet: its keys are added when GPW-148 is ready.
