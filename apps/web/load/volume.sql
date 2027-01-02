-- GPW-93, criterion 2 (NFR-027): 1,000 items with their open auctions, and 10,000 bids, 10 in each one.
-- LOCAL STACK ONLY. It adds invented rows and deletes nothing:
--   docker compose -f infra/compose.local.yml exec -T db psql -v ON_ERROR_STOP=1 -U live_auctions < apps/web/load/volume.sql
-- Every auction is open, because that is the heaviest list that the catalogue can show.
BEGIN;

CREATE TEMP TABLE people ON COMMIT DROP AS
SELECT n, gen_random_uuid() AS id FROM generate_series(0, 10) AS n; -- 0 is the seller, the others bid

-- Nobody can sign in with these accounts: this is not the hash of any password.
INSERT INTO users (id, email, password_hash, display_name, city)
SELECT id, 'volume.' || id || '@example.test', 'no-password', 'Volume Person ' || n, 'Quito' FROM people;
INSERT INTO user_roles (user_id, role)
SELECT id, CASE WHEN n = 0 THEN 'SELLER' ELSE 'BUYER' END FROM people;

CREATE TEMP TABLE lots ON COMMIT DROP AS
SELECT n, gen_random_uuid() AS item_id, gen_random_uuid() AS auction_id FROM generate_series(1, 1000) AS n;

INSERT INTO items (id, seller_id, title, description, category, starting_price)
SELECT item_id, (SELECT id FROM people WHERE n = 0), 'Volume item ' || lots.n,
       'Invented item number ' || lots.n || ' of the volume test. It has the length of a short real description.',
       (ARRAY['CAMERAS', 'MUSIC', 'BIKES', 'HOME'])[1 + lots.n % 4], 10
FROM lots;

-- Ten bids from 10 to 55, in raises of 5. The last one leads.
INSERT INTO auctions (id, item_id, status, current_price, minimum_raise, bid_count, leader_id, closes_at, version)
SELECT auction_id, item_id, 'OPEN', 55, 5, 10, (SELECT id FROM people WHERE n = 10),
       now() + interval '2 days' + lots.n * interval '1 minute', 11
FROM lots;
INSERT INTO bids (auction_id, user_id, amount, status, idempotency_key, created_at)
SELECT auction_id, people.id, 5 + 5 * people.n, CASE WHEN people.n = 10 THEN 'ACCEPTED' ELSE 'OUTBID' END,
       'volume-' || people.n, now() - (11 - people.n) * interval '1 minute'
FROM lots CROSS JOIN people WHERE people.n > 0;

COMMIT;
ANALYZE;
