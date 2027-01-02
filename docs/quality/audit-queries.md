# Audit queries

SQL to explain any price, winner or payment of the platform. Jira: GPW-80 and GPW-90. Spec: [`GPW-80-audit-record.md`](../specs/GPW-80-audit-record.md).

**For the technical team only.** No endpoint gives this data. The queries only read, and they return ids, never names, e-mails or card data.

## Use them

In the local stack, with the id of an auction:

```bash
docker compose exec db psql -U live_auctions live_auctions -v auction_id=<id of the auction>
```

Then paste a query. `:'auction_id'` is the value of that command.

## The bids of an auction, accepted and rejected

```sql
select created_at, status as result, amount, user_id
from bids
where auction_id = :'auction_id'
union all
select created_at, reason, amount, user_id
from rejected_bids
where auction_id = :'auction_id'
order by created_at;
```

An accepted bid says `ACCEPTED`, `OUTBID`, `WON` or `LOST`. A rejected one says the code that the bidder got: `BID_TOO_LOW`, `AUCTION_CLOSED`, `SELLER_CANNOT_BID`, `PAYMENT_PENDING` or `CARD_REQUIRED`.

These requests are not in the record, because they are not a bid:

- Without a valid amount (`400`), or for an auction that does not exist (`404`).
- With an `Idempotency-Key` already used with another amount (`409 IDEMPOTENCY_KEY_REUSED`).
- Over the request limit (`429`). The log has a `RATE_LIMITED` line with the user.

## The winner

```sql
select a.id as auction_id, a.closes_at, a.outcome, b.id as highest_bid_id, b.user_id, b.amount,
       b.id = a.winner_bid_id as is_the_winner
from auctions a
join lateral (select * from bids where auction_id = a.id order by amount desc limit 1) b on true
where a.id = :'auction_id' and a.status = 'CLOSED';
```

`is_the_winner` must be true. No rows means that the auction is open or had no bids.

## The payments

```sql
select p.created_at, p.updated_at, b.user_id, 'CHARGE' as type, p.attempt_number, p.amount, p.currency,
       p.status as result, p.provider_reference, p.send_error, p.recovery_deadline
from payment_attempts p
join bids b on b.id = p.bid_id
where b.auction_id = :'auction_id'
order by p.attempt_number;
```

`FAILED` is a decline: `updated_at` says when Stripe told it, and `recovery_deadline` until when the winner could pay with another card. Search the `provider_reference` in the Stripe dashboard for the reason of the bank.

## Every closed auction at once

It must return no rows: each closed auction with bids has its highest bid as the winner.

```sql
select a.id, a.winner_bid_id, b.id as highest_bid_id
from auctions a
join lateral (select * from bids where auction_id = a.id order by amount desc limit 1) b on true
where a.status = 'CLOSED' and a.winner_bid_id is distinct from b.id;
```

## How long the data is kept

Nothing is deleted, so every row stays while the database exists. That is more than the 90 days that the Product Owner asked for on 2026-12-28.
