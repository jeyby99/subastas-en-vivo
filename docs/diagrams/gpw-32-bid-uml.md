# Bid processing UML

The diagrams describe the bid workflow from the concurrency ADR. Bid placement and closing are design behavior where the scaffold still has stubs. Payment is a proposed class.

```mermaid
classDiagram
  class User {
    UUID id
    Role role
  }
  class Item {
    UUID id
    Decimal startingPrice
  }
  class Auction {
    UUID id
    DateTime closesAt
    Decimal currentPrice
    Decimal minimumRaise
    long version
  }
  class Bid {
    UUID id
    Decimal amount
    String idempotencyKey
  }
  class Payment {
    UUID id
    Decimal amount
    String providerReference
    String status
  }
  User "1" --> "0..*" Item : owns
  Item "1" --> "0..*" Auction : listed in
  User "1" --> "0..*" Bid : places
  Auction "1" --> "0..*" Bid : receives
  Auction "1" --> "0..1" Bid : records winner
  Bid "1" ..> "0..*" Payment : may have payment attempts
```

```mermaid
sequenceDiagram
  actor Buyer
  participant API as Bid API
  participant DB as PostgreSQL
  participant Broker as STOMP broker
  participant Cache as Redis
  Buyer->>API: POST bid with idempotency key
  API->>API: Authenticate and validate request shape
  API->>DB: Begin and lock auction row
  Note over API,DB: Competing bids and closing wait on the same auction lock
  alt Same key and same request
    DB-->>API: Existing bid
    API->>DB: End transaction and release lock
    API-->>Buyer: Return original result
  else Same key with different request
    API->>DB: Roll back and release lock
    API-->>Buyer: Reject conflicting retry
  else New request
    DB-->>API: Locked status, price and closing time
    alt Auction closed, invalid bidder or bid below minimum
      API->>DB: Roll back and release lock
      API-->>Buyer: Reject bid
    else Bid valid
      API->>DB: Save bid, update price and increment version
      API->>DB: Commit and release lock
      API-->>Buyer: Confirm accepted bid
      API->>Broker: Publish committed bid and price with version
      API->>Cache: Refresh price projection from committed state
    end
  end
```

For two bids of $105 against $100 with a $5 minimum raise, the first committed bid advances the next minimum to $110. The waiting transaction checks against that new value.
