# Live Auctions C4 diagrams

## System context

![diagram](./gpw-31-c4-rendered-1.svg)

## Containers

![diagram](./gpw-31-c4-rendered-2.svg)

The auction app is a React + Vite PWA, as decided in ADR-0001 (GPW-34); public content stays in the Astro landing page fed by Strapi. The CMS serves editorial content separately from live auction state. The payment integration is planned for Sprint 3 and the Redis projection is optional.
