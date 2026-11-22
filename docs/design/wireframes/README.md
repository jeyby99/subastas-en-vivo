# Wireframes: main auction flow

Jira task **GPW-35** (Sprint 1, epic E4 UX/UI design). Owner: Jhon. Reviewer: Julian.

Low-fidelity, mobile-first wireframes (390 × 844, an average phone) of the main flow. Grays only: they fix the **structure and content priority** of each screen, not the visual style. The visual design comes in the prototypes (GPW-36 mobile, GPW-37 tablet, GPW-38 desktop).

The wireframes are rendered from the clickable prototype in [`../prototype`](../prototype/), so the images and the clickable version always match.

## Flow

```
Sign up ──► Product list ──► Auction room ──► Bid
   ▲              │                              │
Log in ◄──────────┤                              ├─► accepted / outbid / closed
                  └──► Publish an item (seller)
```

Bottom navigation on every screen: **Subastas** (product list) · **Vender** (publish) · **Mi cuenta** (log in or sign up).

## Screens

| # | Screen | Image | What it must show, in order of priority |
|---|---|---|---|
| 1 | Log in | [01-login.png](01-login.png) | Email, password, one primary action, link to sign up |
| 2 | Sign up | [02-sign-up.png](02-sign-up.png) | Name, email, password twice, **card for bidding** (provider's secure fields, nothing charged until you win), acceptance of the terms and the 10% withdrawal penalty |
| 3 | Product list | [03-product-list.png](03-product-list.png) | Search, category chips, one card per auction with photo, **current price**, **time left** (bold when under 10 minutes) and number of bids |
| 4 | Auction room + bid | [04-auction-room.png](04-auction-room.png) | Photo, title, seller and condition; a bid panel with **current price**, time left, the minimum bid (price + $5), the bid button and the bid history |
| 5 | Publish an item | [05-publish-item.png](05-publish-item.png) | Photos, title, description, category, starting price, closing time, reminder of the +$5 rule |

![Log in](01-login.png) ![Sign up](02-sign-up.png) ![Product list](03-product-list.png) ![Auction room](04-auction-room.png) ![Publish an item](05-publish-item.png)

## Bid states in the auction room

The bid panel has one message area that changes with the state of the user's bid:

| State | Message (interface text) |
|---|---|
| Pending | "Enviando tu puja de $X…" and the button is disabled, so a double tap cannot send two bids |
| Accepted | "Tu puja de $X es la más alta." |
| Outbid | "Te superaron con $Y. Puja de nuevo…" and the field suggests the new minimum |
| Closed, won | "¡Ganaste! Cobramos $X a tu tarjeta registrada." |
| Closed, lost | "Subasta cerrada. El precio final fue $X." |

In the clickable prototype, "Controles del prototipo" in the auction room simulates being outbid and closing the auction, so reviewers can see every state.

## Design decisions

- **Mobile first.** Most bids happen on a phone, so the phone layout is designed first and larger screens adapt it.
- **Price and time first.** In the list and in the room, the current price and the time left are the most visible elements, because they drive the decision to bid.
- **Touch targets of at least 48 px** for buttons, inputs and navigation items.
- **Bottom navigation** on phones: the three main areas are reachable with the thumb.
- **No card numbers in our forms.** The sign-up screen reserves a block for the payment provider's secure fields, as decided in the payments section of the proposal.
- **Interface text in Spanish** for Ecuadorian users; code and documentation in English.

## Open the clickable wireframes

```powershell
cd docs/design/prototype
npm.cmd ci
npm.cmd run dev
```

Open http://127.0.0.1:5180.
