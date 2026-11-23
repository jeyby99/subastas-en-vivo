# Prototypes: mobile, tablet and desktop

Clickable prototypes of Live Auctions for epic E4 (UX/UI). They are built from the wireframes of GPW-35 and run from [`../prototype`](../prototype/).

| Size | Jira task | Reviewer | Screens |
|---|---|---|---|
| Mobile (390 × 844) | GPW-36 | Julian | [`mobile/`](mobile/) |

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
