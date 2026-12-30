// gRPC server that prepares the notices of a closed auction (GPW-157). A notice is a line in the log:
// the e-mails belong only to the n8n workflow of GPW-154.
import { fileURLToPath } from 'node:url';
import grpc from '@grpc/grpc-js';
import protoLoader from '@grpc/proto-loader';

const PROTO = fileURLToPath(new URL('../api/src/main/proto/notifications.proto', import.meta.url));

export const { Notifications } = grpc.loadPackageDefinition(
  protoLoader.loadSync(PROTO, { enums: String, defaults: true }),
).liveauctions.notifications.v1;

function noticesOf({ auctionId, title, outcome, sellerId, winnerId, finalPrice }) {
  if (outcome === 'OUTCOME_WITHOUT_BIDS') {
    return [{ auctionId, to: sellerId, role: 'SELLER', text: `"${title}" closed without bids` }];
  }
  return [
    { auctionId, to: sellerId, role: 'SELLER', text: `"${title}" closed at ${finalPrice}` },
    { auctionId, to: winnerId, role: 'WINNER', text: `You are the provisional winner of "${title}" at ${finalPrice}` },
  ];
}

/** Starts the server and resolves with it and its port. Port 0 takes a free one, for the tests. */
export function start(port, write = (notice) => console.log(JSON.stringify(notice))) {
  // shortcut: in memory, so a restart forgets it. Enough while the API calls once and never retries.
  const announced = new Set();
  const server = new grpc.Server();
  server.addService(Notifications.service, {
    auctionClosed({ request }, callback) {
      if (!request.auctionId || request.outcome === 'OUTCOME_UNSPECIFIED') {
        callback({ code: grpc.status.INVALID_ARGUMENT, details: 'auction_id and outcome are required' });
        return;
      }
      const notices = announced.has(request.auctionId) ? [] : noticesOf(request);
      announced.add(request.auctionId);
      notices.forEach(write);
      callback(null, { notices: notices.length });
    },
  });
  return new Promise((resolve, reject) => {
    // No TLS: only for the private network of Docker Compose.
    server.bindAsync(`0.0.0.0:${port}`, grpc.ServerCredentials.createInsecure(), (error, bound) =>
      error ? reject(error) : resolve({ server, port: bound }),
    );
  });
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const { server, port } = await start(Number(process.env.PORT ?? 50051));
  console.log(`Notifications listens on port ${port}`);
  process.on('SIGTERM', () => server.tryShutdown(() => process.exit(0)));
}
