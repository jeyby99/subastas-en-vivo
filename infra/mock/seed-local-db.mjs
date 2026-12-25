// Loads the mock data into the database of the local stack (GPW-234). LOCAL ONLY, see README.md.
//   node infra/mock/seed-local-db.mjs            loads it
//   node infra/mock/seed-local-db.mjs --print    only shows the SQL
// It never deletes anything. The users are created once; every run adds six new auctions.
import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { buildModel, data } from './mock-data.mjs';

/** BCrypt of "demo1234", the password of the sample accounts of the web mock. Public on purpose. */
const PASSWORD_HASH = '$2a$10$bdEyd/N8WZL.NZ2i.em9PODC/4Cyp5uS5Q8gxyAT5jHFsc3gZO5Qy';
/** The password that compose.yaml publishes. QA and PROD take theirs from the environment. */
const LOCAL_PASSWORD = 'live_auctions';

const text = (value) => (value === null ? 'NULL' : `'${String(value).replaceAll("'", "''")}'`);

function buildSql() {
  const emailOf = Object.fromEntries(data.users.map((user) => [user.id, user.email]));
  // By e-mail and not by id: the account may already exist with another id.
  const userId = (id) => `(SELECT id FROM users WHERE email = ${text(emailOf[id])})`;
  const sql = ['BEGIN;'];
  for (const user of data.users) {
    sql.push(
      `INSERT INTO users (id, email, password_hash, display_name, city) VALUES (${text(user.id)}, ${text(user.email)}, ${text(PASSWORD_HASH)}, ${text(user.displayName)}, ${text(user.city)}) ON CONFLICT (email) DO NOTHING;`,
      ...['BUYER', 'SELLER'].map(
        (role) => `INSERT INTO user_roles (user_id, role) VALUES (${userId(user.id)}, '${role}') ON CONFLICT DO NOTHING;`,
      ),
    );
  }
  for (const { auction, bids } of buildModel()) {
    const itemId = randomUUID();
    const auctionId = randomUUID();
    const bidIds = bids.map(() => randomUUID());
    const winner = auction.winnerBidId ? bidIds.at(-1) : null;
    sql.push(
      `INSERT INTO items (id, seller_id, title, description, category, starting_price, created_at) VALUES ('${itemId}', ${userId(auction.sellerId)}, ${text(auction.title)}, ${text(auction.description)}, '${auction.category}', ${auction.startingPrice}, '${auction.createdAt}');`,
      `INSERT INTO auctions (id, item_id, status, outcome, current_price, minimum_raise, bid_count, leader_id, closes_at, version, created_at) VALUES ('${auctionId}', '${itemId}', '${auction.status}', '${auction.outcome}', ${auction.currentPrice}, ${auction.minimumRaise}, ${bids.length}, ${auction.leaderId ? userId(auction.leaderId) : 'NULL'}, '${auction.closesAt}', ${auction.version}, '${auction.createdAt}');`,
      ...bids.map(
        (bid, index) =>
          `INSERT INTO bids (id, auction_id, user_id, amount, status, idempotency_key, created_at) VALUES ('${bidIds[index]}', '${auctionId}', ${userId(bid.bidderId)}, ${bid.amount}, '${bid.status}', '${randomUUID()}', '${bid.createdAt}');`,
      ),
    );
    if (winner) {
      sql.push(`UPDATE auctions SET winner_bid_id = '${winner}' WHERE id = '${auctionId}';`);
      // The provider reference marks the attempt as sent, so the payments retry never calls Stripe for it.
      sql.push(
        `INSERT INTO payment_attempts (id, bid_id, attempt_number, status, amount, currency, provider_reference, created_at, updated_at) VALUES ('${randomUUID()}', '${winner}', 1, '${auction.paymentStatus}', ${auction.finalPrice}, 'USD', 'mock_${randomUUID()}', '${auction.closesAt}', '${auction.closesAt}');`,
      );
    }
  }
  sql.push('COMMIT;');
  return sql.join('\n');
}

const docker = (args, options = {}) => execFileSync('docker', args, { encoding: 'utf8', ...options });

function stop(reason) {
  console.error(`Nothing was loaded: ${reason}`);
  process.exit(1);
}

/** Three independent reasons not to write. Any of them stops the script before the first INSERT. */
function requireLocalDatabase(compose) {
  const endpoint = process.env.DOCKER_HOST || docker(['context', 'inspect', '--format', '{{.Endpoints.docker.Host}}']).trim();
  if (!/^(npipe|unix):/.test(endpoint)) stop('Docker points to another computer.');
  const container = docker([...compose, 'ps', '--quiet', 'db']).trim();
  if (!container) stop('the local database is not running. Start it with: docker compose up --build -d');
  const env = JSON.parse(docker(['inspect', '--format', '{{json .Config.Env}}', container]));
  if (!env.includes(`POSTGRES_PASSWORD=${LOCAL_PASSWORD}`)) stop('this is not the database of compose.yaml.');
}

const args = process.argv.slice(2);
if (args.includes('--print')) {
  console.log(buildSql());
} else {
  const project = args.find((arg) => arg.startsWith('--project='))?.slice('--project='.length);
  const compose = ['compose', ...(project ? ['--project-name', project] : [])];
  requireLocalDatabase(compose);
  const psql = ['exec', '-T', 'db', 'psql', '--quiet', '--set', 'ON_ERROR_STOP=1', '-U', 'live_auctions', '-d', 'live_auctions'];
  docker([...compose, ...psql], { input: buildSql(), stdio: ['pipe', 'inherit', 'inherit'] });
  console.log(`Loaded ${data.users.length} users (if they were missing) and ${data.auctions.length} auctions.`);
  console.log(`Sign in as ${data.users.map((user) => user.email).join(', ')} with the password demo1234.`);
}
