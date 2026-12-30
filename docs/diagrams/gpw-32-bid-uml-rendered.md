# Bid processing UML

> **Target design of Sprint 1.** What is built and runs today is in the [as-built, sections 5 and 6](../architecture/as-built.md#5-software-low-level).

Aligned with the business flows of GPW-29 and with ADR-0002. Three diagrams: the domain classes, Flow 01 (place a bid), and Flows 02 and 03 (close an auction, failed payment and second bidder).

## Class diagram

![diagram](./gpw-32-bid-uml-rendered-1.svg)

Rules shown by the model: a seller can edit or cancel a listing only before the first accepted bid; a declined payment is not a withdrawal and carries no penalty; a voluntary withdrawal within 24 hours carries a 10% penalty.

## Flow 01 · Place a bid

![diagram](./gpw-32-bid-uml-rendered-2.svg)

Minimum amount: the starting price for the first bid, otherwise the current accepted bid plus USD 5. For two bids of $105 against $100, the first committed bid moves the minimum to $110 and the waiting transaction is checked against that value. The buyer never sees a bid as accepted until the server confirms it.

## Flows 02 and 03 · Close an auction, failed payment and second bidder

![diagram](./gpw-32-bid-uml-rendered-3.svg)

A declined payment is not a voluntary withdrawal and does not trigger the penalty. No charge happens when a bid is placed; charging starts only after closing. A voluntary withdrawal passes the purchase to the next eligible bidder at once, with the same single charge used when the recovery window expires (SRS PO-15, GPW-107).
