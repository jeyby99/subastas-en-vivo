# GPW 18 Database options

Proposal pending the instructor checklist. PostgreSQL stores authoritative users, listings, auctions, bids and payment attempts with constraints and transactions. A document store such as MongoDB could store variable product attributes if PostgreSQL JSONB no longer meets the query needs. Redis could serve a rebuildable live-price projection with TTL and versions. A vector index such as pgvector supports similarity search over listing embeddings, while the relational database still controls availability and access. Keep SQLite local to the Strapi demo.

Start with relational data and add projections or indexes after measuring a concrete need. Restore or recompute derivative data from its authoritative record. Do not commit a bid through a cache.

Sources: [PostgreSQL locking](https://www.postgresql.org/docs/current/explicit-locking.html), [MongoDB modeling](https://www.mongodb.com/docs/manual/data-modeling/), [Redis](https://redis.io/docs/latest/) and [pgvector](https://github.com/pgvector/pgvector).
