# Bid processing UML

> **Target design of Sprint 1.** What is built and runs today is in the [as-built, sections 5 and 6](../architecture/as-built.md#5-software-low-level).

Aligned with the business flows of GPW-29 and with ADR-0002. Three diagrams: the domain classes, Flow 01 (place a bid), and Flows 02 and 03 (close an auction, failed payment and second bidder).

## Class diagram

```mermaid
classDiagram
  class User {
    UUID id
    String email
    String displayName
  }
  class PaymentCard {
    UUID id
    String providerToken
    boolean verified
  }
  class Item {
    UUID id
    String title
    Decimal startingPrice
  }
  class Auction {
    UUID id
    AuctionStatus status
    AuctionOutcome outcome
    DateTime closesAt
    Decimal currentPrice
    Decimal minimumRaise
    long version
    +canBeEdited() boolean
  }
  class Bid {
    UUID id
    Decimal amount
    BidStatus status
    String idempotencyKey
    DateTime createdAt
  }
  class PaymentAttempt {
    UUID id
    int attemptNumber
    PaymentStatus status
    String providerReference
    DateTime recoveryDeadline
  }
  class Withdrawal {
    UUID id
    Decimal penaltyAmount
    DateTime createdAt
  }
  class AuctionStatus {
    <<enumeration>>
    OPEN
    CLOSED
  }
  class AuctionOutcome {
    <<enumeration>>
    PENDING
    SOLD
    CLOSED_WITHOUT_SALE
  }
  class BidStatus {
    <<enumeration>>
    ACCEPTED
    OUTBID
    WINNER
    LOST
  }
  class PaymentStatus {
    <<enumeration>>
    PENDING
    SUCCEEDED
    DECLINED
    EXPIRED
  }
  User "1" --> "0..1" PaymentCard : verifies
  User "1" --> "0..*" Item : sells
  Item "1" --> "0..*" Auction : listed in
  User "1" --> "0..*" Bid : places
  Auction "1" --> "0..*" Bid : receives
  Auction "1" --> "0..1" Bid : provisional winner
  Bid "1" --> "0..*" PaymentAttempt : charged through
  Bid "1" --> "0..1" Withdrawal : voluntary withdrawal
```

Rules shown by the model: a seller can edit or cancel a listing only before the first accepted bid; a declined payment is not a withdrawal and carries no penalty; a voluntary withdrawal within 24 hours carries a 10% penalty.

## Flow 01 · Place a bid

```mermaid
sequenceDiagram
  actor Buyer
  participant API as Bid API
  participant DB as PostgreSQL
  participant Broker as STOMP broker
  participant Notify as Notification service
  Buyer->>API: POST bid with Idempotency-Key
  API->>API: Authenticated? Verified payment card?
  API->>API: Rate limit, at most 10 bids per minute
  alt Not authenticated, no verified card or limit exceeded
    API-->>Buyer: Reject, no bid recorded
  else Request allowed
    API->>DB: Begin and lock auction row
    Note over API,DB: Competing bids and the closing scheduler wait on the same lock
    alt Same bidder and same key already stored
      DB-->>API: Existing bid
      API->>DB: End transaction and release lock
      API-->>Buyer: Return the original result
    else New request
      DB-->>API: Locked status, price, closing time, seller
      alt Seller bids, auction closed by server clock, or amount below minimum
        API->>DB: Roll back and release lock
        API-->>Buyer: Reject with reason and minimum amount
      else Bid valid
        API->>DB: Save bid, mark previous leader OUTBID, update price, increment version
        API->>DB: Commit and release lock
        API-->>Buyer: Confirm accepted bid
        API->>Broker: Publish price and bid with version
        API->>Notify: Tell the previous leader they were outbid
      end
    end
  end
```

Minimum amount: the starting price for the first bid, otherwise the current accepted bid plus USD 5. For two bids of $105 against $100, the first committed bid moves the minimum to $110 and the waiting transaction is checked against that value. The buyer never sees a bid as accepted until the server confirms it.

## Flows 02 and 03 · Close an auction, failed payment and second bidder

```mermaid
sequenceDiagram
  participant Clock as Closing scheduler
  participant DB as PostgreSQL
  participant PSP as Payment provider
  participant Notify as Notification service
  participant Broker as STOMP broker
  Clock->>DB: Lock due auction row (server clock reached closesAt)
  Clock->>DB: Status CLOSED, no more bids
  alt No accepted bids
    Clock->>DB: Outcome CLOSED_WITHOUT_SALE
    Clock->>Broker: Publish closed status
  else Highest accepted bid exists
    Clock->>DB: Record provisional winner
    Clock->>Broker: Publish closed status and winner
    Clock->>Notify: Notify winner and seller
    Clock->>PSP: Charge winner with provider token
    alt Payment succeeds
      Clock->>DB: Payment SUCCEEDED, outcome SOLD
      Clock->>Notify: Sale completed
    else Payment declined
      Clock->>DB: Payment DECLINED, recovery deadline = now + 24 h
      Clock->>Notify: Ask winner to update the card within 24 h
      alt Winner withdraws voluntarily within 24 h
        Clock->>DB: Record withdrawal, no penalty because the original charge was declined
        Clock->>DB: Find next eligible bidder by amount (PO-15, GPW-107)
        alt No next eligible bidder
          Clock->>DB: Outcome CLOSED_WITHOUT_SALE
        else Next bidder exists
          Clock->>Notify: Notify second bidder
          Clock->>PSP: Charge the second bidder's own accepted bid
          Clock->>DB: SOLD if it succeeds, otherwise CLOSED_WITHOUT_SALE
        end
      else Winner fixes the card within 24 h
        Clock->>PSP: Retry charge
        Clock->>DB: Outcome SOLD if the retry succeeds
      else Window expires without payment
        Clock->>DB: Find next eligible bidder by amount
        alt No next eligible bidder
          Clock->>DB: Outcome CLOSED_WITHOUT_SALE
        else Next bidder exists
          Clock->>Notify: Notify second bidder
          Clock->>PSP: Charge the second bidder's own accepted bid
          Clock->>DB: SOLD if it succeeds, otherwise CLOSED_WITHOUT_SALE
        end
      end
    end
  end
```

A declined payment is not a voluntary withdrawal and does not trigger the penalty. No charge happens when a bid is placed; charging starts only after closing. A voluntary withdrawal passes the purchase to the next eligible bidder at once, with the same single charge used when the recovery window expires (SRS PO-15, GPW-107).
