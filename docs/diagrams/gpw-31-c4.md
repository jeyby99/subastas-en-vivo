# Live Auctions C4 diagrams

> **Target design of Sprint 1.** What is built and runs today is in the [as-built architecture](../architecture/as-built.md).

Aligned with the business flows of GPW-29 (place a bid, close an auction, failed payment and second bidder) and with ADR-0001 and ADR-0002. The MVP has two marketplace roles, buyer and seller; every registered user can act as either. An administrator role is out of scope (GPW-29, scope note).

## System context

```mermaid
flowchart LR
  Buyer["Buyer · verifies a card, bids, pays when winning"] -->|HTTPS| Platform["Live Auctions · software system"]
  Seller["Seller · publishes, edits or cancels listings before the first bid"] -->|HTTPS| Platform
  Platform -->|"Card verification, charge after closing, retry"| PSP["Payment provider · Stripe test mode"]
  PSP -.->|"Signed payment events (webhooks)"| Platform
  Platform -->|"Bid accepted, outbid, winner, payment failed, recovery window"| Mail["Notification channel · email"]
  Visitor["Visitor"] -->|Reads| Landing["Public landing · Astro + Strapi"]
```

## Containers

```mermaid
flowchart LR
  User["Buyer / seller"]
  subgraph Platform["Live Auctions"]
    Edge["Nginx gateway · static files, HTTP and WebSocket proxy"]
    Web["Auction PWA · React + Vite (ADR-0001)"]
    API["Spring Boot API · auth, listings, bids, rate limit, STOMP"]
    Scheduler["Closing scheduler · server clock, winner, payment recovery"]
    Notify["Notification service · email events"]
    DB[("PostgreSQL · auctions, bids, cards, payment attempts")]
    Landing["Astro landing · static HTML"]
    CMS["Strapi · editorial content only"]
    Landing -->|Reads JSON at build time| CMS
    Edge -->|Serves| Web
    Edge -->|REST and WebSocket upgrade| API
    API -->|SQL, row lock per auction| DB
    Scheduler -->|Same row lock as bids| DB
    API --> Notify
    Scheduler --> Notify
  end
  User -->|HTTPS| Edge
  User -->|Reads| Landing
  API -->|Card verification · provider token only| PSP["Payment provider"]
  Scheduler -->|Charge winner, retry, next bidder| PSP
  PSP -.->|Webhooks| API
```

Notes:

- Only the payment provider stores card data; the platform keeps the provider token and a verified flag.
- Redis is optional (ADR-0002) and is not part of the MVP containers.
- The CMS holds editorial content only. Auctions and bids live in PostgreSQL.
