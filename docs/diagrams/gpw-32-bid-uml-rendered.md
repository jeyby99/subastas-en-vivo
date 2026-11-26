# Bid processing UML

The diagrams describe the bid workflow from the concurrency ADR. Bid placement and closing are design behavior where the scaffold still has stubs. Payment is a proposed class.

![diagram](./gpw-32-bid-uml-rendered-1.svg)

![diagram](./gpw-32-bid-uml-rendered-2.svg)

For two bids of $105 against $100 with a $5 minimum raise, the first committed bid advances the next minimum to $110. The waiting transaction checks against that new value.
