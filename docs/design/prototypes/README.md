# Prototypes: mobile, tablet and desktop

Clickable prototypes of Live Auctions for epic E4 (UX/UI). They are built from the wireframes of GPW-35 and run from [`../prototype`](../prototype/).

| Size | Jira task | Reviewer | Screens |
|---|---|---|---|
| Mobile (390 × 844) | GPW-36 | Julian | [`mobile/`](mobile/) |
| Tablet (834 × 1194) | GPW-37 | Joel | [`tablet/`](tablet/) |
| Desktop (1440 × 1024) | GPW-38 | Joel | [`desktop/`](desktop/) |

## How to open them

```powershell
cd docs/design/prototype
npm.cmd ci
npm.cmd run dev
```

Open http://127.0.0.1:5180 and use the browser's device toolbar (F12, then Ctrl+Shift+M) to pick the size. Every link, filter, form and bid button works. Add `?wf` before the `#` (http://127.0.0.1:5180/?wf#/auctions) to switch back to the gray wireframe.

## Visual design

Same palette as the project proposal, so slides, landing page and app look like one product.

| Token | Color | Use |
|---|---|---|
| Ink | `#1B1C20` | Top bar, bid panel, main text |
| Cream | `#F1EDE6` | Page background |
| Orange | `#FF7A45` | Primary actions, highest bid, active navigation |
| Rust | `#B9430F` | Links, urgent time left, outbid and errors |
| Green | `#2F7D4F` | Accepted bid, won auction |
| Line | `#DDD6CB` | Borders and dividers |

- **Typography:** the system font stack (Segoe UI on Windows, San Francisco on Apple, Roboto on Android): fast and native on every device.
- **Contrast:** dark text on orange buttons and light text on the dark bid panel keep a high contrast ratio.
- **Focus:** every interactive element shows an orange focus ring for keyboard users.
- **Touch targets:** buttons, inputs and navigation items are at least 48 px tall.

## Mobile (GPW-36)

| Screen | Image |
|---|---|
| Log in | [01-login.png](mobile/01-login.png) |
| Sign up with the card block | [02-sign-up.png](mobile/02-sign-up.png) |
| Product list | [03-product-list.png](mobile/03-product-list.png) |
| Auction room | [04-auction-room.png](mobile/04-auction-room.png) |
| Publish an item | [05-publish-item.png](mobile/05-publish-item.png) |
| Bid accepted | [06-bid-accepted.png](mobile/06-bid-accepted.png) |
| Outbid | [07-bid-outbid.png](mobile/07-bid-outbid.png) |
| Auction closed | [08-auction-closed.png](mobile/08-auction-closed.png) |

Mobile layout choices:

- **Bottom navigation** with an orange indicator on the active section.
- **One column.** In the list, each card puts the photo on the left and price, time and bids on the right, so four auctions fit on one screen.
- **Dark bid panel** in the auction room: it separates the action area from the product information and makes the price the brightest element.
- **Bid states** appear above the bid field, color-coded: amber pending, green accepted, rust outbid, gray closed.

![Product list](mobile/03-product-list.png) ![Auction room](mobile/04-auction-room.png) ![Outbid](mobile/07-bid-outbid.png)

## Clickable flow to review

1. **Mi cuenta → Crear cuenta → Crear cuenta** goes to the product list.
2. Filter by **Música** or search "bici".
3. Open **Cámara de rollo vintage** and tap **Pujar $105**: "Enviando…", then "Tu puja de $105 es la más alta".
4. Open **Controles del prototipo** → **Simular que te superan**: the outbid message and a new minimum of $115.
5. **Cerrar la subasta**: the closed state.
6. **Vender** → fill the form → **Publicar**: confirmation screen.

## Tablet (GPW-37)

Breakpoint: **600 px and wider**. Same components and colors as mobile; only the layout changes (`@media (min-width: 600px)` in `layout.css`).

| Screen | Image |
|---|---|
| Log in | [01-login.png](tablet/01-login.png) |
| Sign up with the card block | [02-sign-up.png](tablet/02-sign-up.png) |
| Product list | [03-product-list.png](tablet/03-product-list.png) |
| Auction room | [04-auction-room.png](tablet/04-auction-room.png) |
| Publish an item | [05-publish-item.png](tablet/05-publish-item.png) |
| Bid accepted | [06-bid-accepted.png](tablet/06-bid-accepted.png) |
| Outbid | [07-bid-outbid.png](tablet/07-bid-outbid.png) |
| Auction closed | [08-auction-closed.png](tablet/08-auction-closed.png) |

What changes from mobile:

- **Top navigation** in the dark bar replaces the bottom bar; the active section is an orange pill. On a tablet the hands hold the sides, so the top is easier to reach than on a phone.
- **Product list in two columns** with the photo on top of each card, and search next to the title.
- **Auction room:** photo and product information side by side; the bid panel takes the full width below, with the bid field and the button on one line.
- **Forms** (log in, sign up, publish) sit in a centered white card no wider than 480–640 px, so lines stay easy to read; price and closing time share a row.

![Product list](tablet/03-product-list.png) ![Outbid](tablet/07-bid-outbid.png)

## Desktop (GPW-38)

Breakpoint: **1024 px and wider** (`@media (min-width: 1024px)` in `layout.css`). It builds on the tablet layout.

| Screen | Image |
|---|---|
| Log in | [01-login.png](desktop/01-login.png) |
| Sign up with the card block | [02-sign-up.png](desktop/02-sign-up.png) |
| Product list | [03-product-list.png](desktop/03-product-list.png) |
| Auction room | [04-auction-room.png](desktop/04-auction-room.png) |
| Publish an item | [05-publish-item.png](desktop/05-publish-item.png) |
| Bid accepted | [06-bid-accepted.png](desktop/06-bid-accepted.png) |
| Outbid | [07-bid-outbid.png](desktop/07-bid-outbid.png) |
| Auction closed | [08-auction-closed.png](desktop/08-auction-closed.png) |

What changes from tablet:

- **Content column of 1200 px**, centered, with the top bar aligned to it.
- **Product list in four columns**, so the whole sample catalog fits above the fold.
- **Auction room in two columns:** product photo and details on the left, and a **400 px bid panel on the right that stays visible (sticky)** while the user scrolls through the description and the bid history. Price, state message and bid button are always in view.
- Forms keep the centered card from the tablet layout.

![Product list](desktop/03-product-list.png) ![Bid accepted](desktop/06-bid-accepted.png)

## Consistency across sizes

The three layouts share one component tree, one color palette and the same interface text. Only `layout.css` changes per breakpoint (mobile first: base rules, then `min-width: 600px`, then `min-width: 1024px`). A change to a screen updates all three sizes at once.

