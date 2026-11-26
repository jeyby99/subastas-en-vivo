# Live Auctions C4 diagrams

## System context

```mermaid
flowchart LR
  Buyer["Buyer · browses auctions and submits bids"] -->|HTTPS| Platform["Live Auctions · software system"]
  Seller["Seller · publishes listings"] -->|HTTPS| Platform
  Admin["Administrator · manages user roles"] -->|HTTPS| Platform
  Platform -. "Checkout and signed payment events · proposal" .-> PSP["External payment sandbox"]
```

## Containers

```mermaid
flowchart LR
  Visitor["Buyer / seller / administrator"]
  subgraph Platform["Live Auctions"]
    Edge["Nginx gateway · HTTP and WebSocket proxy"]
    Web["Auction PWA · React scaffold"]
    API["Spring Boot · REST actions and proposed STOMP delivery"]
    DB[("PostgreSQL · transactional auction state")]
    Redis[("Redis · rebuildable price projection")]
    Landing["Astro landing · static HTML"]
    CMS["Strapi · editorial content"]
    SQLite[("SQLite · CMS demo content")]
    Landing -->|Reads JSON at build time| CMS
    CMS --> SQLite
    Edge -->|Serves| Web
    Edge -->|REST and WebSocket upgrade| API
    API -->|SQL| DB
    API -.->|Projection after commit| Redis
  end
  Visitor -->|HTTPS| Edge
  Visitor -->|Reads| Landing
  API -.->|Sandbox integration proposal| Payments["Payment provider"]
```

The auction app is a React + Vite PWA, as decided in ADR-0001 (GPW-34); public content stays in the Astro landing page fed by Strapi. The CMS serves editorial content separately from live auction state. The payment integration is planned for Sprint 3 and the Redis projection is optional.
