# Web app image. Build it from the repository root, because the monorepo has one lockfile:
#   docker build -f apps/web/Dockerfile --build-arg BUILD_MODE=qa -t live-auctions-web .
# Add --build-arg VITE_API_MODE=http for the real API instead of the sample data.

# Stage 1: install the workspace and build the static files with Vite.
FROM node:22-alpine AS build
WORKDIR /repo
# The desktop workspace needs Electron, which is not used to build the web app.
ENV ELECTRON_SKIP_BINARY_DOWNLOAD=1
COPY package.json package-lock.json ./
COPY apps/web/package.json apps/web/
COPY apps/desktop/package.json apps/desktop/
RUN npm ci --no-audit --no-fund
COPY apps/web apps/web
# Vite mode: "qa" for the test branch, "production" for main.
ARG BUILD_MODE=production
# Data source (GPW-100): "mock" (in-browser sample data) or "http" (the API behind Nginx at /api and
# /ws). CI sets it from the VITE_API_MODE_QA / _PROD variables.
ARG VITE_API_MODE=mock
# API Gateway of the environment (GPW-205). Empty = the browser calls /api on its own origin. /ws always
# stays there. VITE_WS_BASE_URL is only for the apps; it is here so that every build takes the same names.
ARG VITE_WEB_API_BASE_URL=
ARG VITE_WS_BASE_URL=
# Error monitoring (GPW-142): the DSN of the Sentry project and the commit. Empty = off. CI passes them
# only to deployment builds (scripts/api-build-config.sh).
ARG VITE_SENTRY_DSN=
ARG VITE_RELEASE=
# Release version shown in the footer (GPW-197). Empty = "Versión de desarrollo".
ARG VITE_APP_VERSION=
RUN VITE_API_MODE="$VITE_API_MODE" VITE_WEB_API_BASE_URL="$VITE_WEB_API_BASE_URL" VITE_WS_BASE_URL="$VITE_WS_BASE_URL" VITE_SENTRY_DSN="$VITE_SENTRY_DSN" VITE_RELEASE="$VITE_RELEASE" VITE_APP_VERSION="$VITE_APP_VERSION" npm run build -w live-auctions-web -- --mode "$BUILD_MODE"

# Stage 2: serve the files with nginx running as a non-root user on port 8080.
# The official unprivileged Nginx image is published on GitHub Container Registry; the
# nginxinc/nginx-unprivileged copy on Docker Hub stopped getting new builds in October 2026.
FROM ghcr.io/nginx/nginx-unprivileged:stable-alpine
# Install the Alpine security fixes released after the base image was built, so the Trivy
# gate in CI passes (GPW-123). The base image runs as user 101; apk needs root.
USER root
RUN apk upgrade --no-cache
USER 101
COPY apps/web/nginx.conf /etc/nginx/conf.d/default.conf
COPY apps/web/nginx/real-ip-ranges.conf /etc/nginx/real-ip-ranges.conf
COPY --from=build /repo/apps/web/dist /usr/share/nginx/html
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/health || exit 1
