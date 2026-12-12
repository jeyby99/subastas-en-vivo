# Figma design system and prototypes (GPW-50)

The UI of Live Auctions is designed in Figma with **Atomic Design**: small parts are combined into bigger ones, and every screen is built from library components, so the three devices stay consistent.

- **Figma file:** [Live Auctions · Design System & Prototypes](https://www.figma.com/design/wetgByWeC7KGxq3EJp7HFD)
- **Jira task:** GPW-50 (owner: Jhon, reviewer: Steven)

![Cover](previews/preview-cover.png)

## File structure

| Page | Content |
| --- | --- |
| Cover | File cover with the project name and two phone previews |
| Design System | Variables, text and effect styles, and the component library: Atoms, Molecules, Organisms, Templates |
| Prototypes | 18 screens (pages) in 6 sections: buyer and seller flows on mobile, tablet and desktop |

## Foundations

All colors, spacing and corner radii are **variables**, and components use them instead of fixed values.

| Token | Value | Use |
| --- | --- | --- |
| Navy 900 | `#0B1530` | Dark surfaces: nav bar, bid panel, hero |
| Blue 600 | `#2E5BFF` | Primary action (Sign in, Publish item) |
| Gold 500 | `#FFB020` | Bidding action (Bid $105, Sell an item) |
| Green 600 | `#12B76A` | Success: you lead, auction published |
| Coral 600 | `#F04438` | Urgency and errors: ending soon, outbid |
| Slate 50 to 600 | `#F5F7FB` to `#475467` | Page background, borders and secondary text |

- **Font:** Plus Jakarta Sans. Text styles: Display, H1, H2, H3, Body, Body Strong, Caption, Label, Price XL and Price MD.
- **Spacing:** 4, 8, 12, 16, 24, 32, 48. **Radius:** 8, 12, 16, 24 and full.
- **Effects:** two shadow styles, Card and Raised.

Navy and gold come from the auction-house idea: a dark "room" and a gold gavel. Blue is used for normal actions, and gold only for bidding.

## Atomic Design levels

| Level | Components (variants) |
| --- | --- |
| Atoms | 14 icons, Button (Primary, Gold, Secondary, Ghost), Input (Default, Focus, Error), Badge (Live, Ending soon, Leading, Outbid, Closed), Chip (Selected Yes / No) |
| Molecules | Form Field (Default, Error), Price Tag (Large light, Large dark, Small), Countdown (Normal, Urgent), Bid Status (Pending, Leading, Outbid, Won), Bid Input |
| Organisms | Product Thumb (Camera, Guitar, Bike, Coffee), Auction Card (Row, Tile), Bid Panel (Open, Leading), Nav Bar (Mobile Top, Mobile Tabs, Tablet, Desktop), Sign In Form, Publish Form |
| Templates | Template/Mobile 390 x 844, Template/Tablet 834 x 1194, Template/Desktop 1440 x 1024 |
| Pages | The 18 screens on the Prototypes page |

![Atoms](previews/preview-ds-atoms.png)
![Molecules](previews/preview-ds-molecules.png)
![Organisms](previews/preview-ds-organisms.png)
![Templates](previews/preview-ds-templates.png)

## Clickable prototypes

Each flow has a starting point in Figma (Prototypes page, right panel, "Flows"). Open a link and click the highlighted elements.

| Flow | Steps | Mobile | Tablet | Desktop |
| --- | --- | --- | --- | --- |
| Buyer | Browse, open the auction room, place a bid, see the new price ($100 to $105) | [Open](https://www.figma.com/proto/wetgByWeC7KGxq3EJp7HFD/Live-Auctions?node-id=16-277&starting-point-node-id=16-277&scaling=scale-down) | [Open](https://www.figma.com/proto/wetgByWeC7KGxq3EJp7HFD/Live-Auctions?node-id=16-440&starting-point-node-id=16-440&scaling=scale-down) | [Open](https://www.figma.com/proto/wetgByWeC7KGxq3EJp7HFD/Live-Auctions?node-id=16-632&starting-point-node-id=16-632&scaling=scale-down) |
| Seller | Sign in, publish an item with a starting price and closing time, see the confirmation | [Open](https://www.figma.com/proto/wetgByWeC7KGxq3EJp7HFD/Live-Auctions?node-id=16-1495&starting-point-node-id=16-1495&scaling=scale-down) | [Open](https://www.figma.com/proto/wetgByWeC7KGxq3EJp7HFD/Live-Auctions?node-id=16-1555&starting-point-node-id=16-1555&scaling=scale-down) | [Open](https://www.figma.com/proto/wetgByWeC7KGxq3EJp7HFD/Live-Auctions?node-id=16-1589&starting-point-node-id=16-1589&scaling=scale-down) |

Interactions (30 in total, the same on every device):

- Buyer: auction card to auction room, **Bid $105** to bid placed, **All auctions** back to browse, **Sell an item** (or the Sell tab) to the seller flow.
- Seller: **Sign in** to publish, **Publish item** to confirmation, **Cancel** back to sign in, **Publish another item** to publish, **View auction** to the buyer's auction room.
- Transition: Smart animate, ease out, 300 ms.

### Buyer flow

![Buyer flow on mobile](previews/preview-buyer-flow-mobile.png)
![Buyer flow on tablet](previews/preview-buyer-flow-tablet.png)
![Buyer flow on desktop](previews/preview-buyer-flow-desktop.png)

### Seller flow

![Seller flow on mobile](previews/preview-seller-flow-mobile.png)
![Seller flow on tablet](previews/preview-seller-flow-tablet.png)
![Seller flow on desktop](previews/preview-seller-flow-desktop.png)

## How to review

1. Open the Figma file and go to **Design System**. Select a component: the right panel shows its variants, and the fill and spacing values are linked to variables.
2. Go to **Prototypes**, select a flow under "Flows" and press **Present** (play icon). Follow the steps listed above.
3. Check that the same auction (Vintage film camera, $100 to $105) and the same seller item (Acoustic guitar, $80) appear on every device.
