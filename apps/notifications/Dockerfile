# Notification service image (GPW-157). Build it from the repository root, because its contract is in apps/api:
#   docker build -f apps/notifications/Dockerfile -t live-auctions-notifications .
FROM node:22-alpine
WORKDIR /app/notifications
COPY apps/notifications/package.json apps/notifications/package-lock.json ./
RUN npm ci --omit=dev --no-audit --no-fund
COPY apps/notifications/server.js ./
# server.js reads it from the same place as in the repository.
COPY apps/api/src/main/proto/notifications.proto ../api/src/main/proto/
USER node
EXPOSE 50051
CMD ["node", "server.js"]
