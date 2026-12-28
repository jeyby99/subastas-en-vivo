# GPW-232 — Mobile version that looks and works like an app

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Ávila |
| Reviewer | Julián Guevara |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-24 (#239): the 38 frames and this spec |
| Jira | GPW-232; related to GPW-218 (QA banner) and GPW-206 (declined payment) |
| Requirements | Instructor's feedback of 2026-12-22: change the mobile view; WCAG 2.2 AA |

## Context

On a phone the app still feels like a small web page. What exists and what is missing, checked in the code on 2026-12-24:

| Part | Today | Missing |
|---|---|---|
| Navigation | Bottom bar with Inicio, Subastas, Vender and Cuenta | Nothing: it stays |
| Auction room | The bid form comes after the photo, the title, the description and the figures | Price, countdown and bid button always in sight |
| Safe areas | The bottom bar reserves the space | The page does not ask for `viewport-fit=cover`, so that space is always 0 |
| Touch targets | Main buttons of 44 px | Small buttons and the icons of the header are 36 px |
| Android | Loads the same web app | Keyboard and back button have not been checked |

## Domain model (DDD)

Not a domain change: layout and styles only.

## Acceptance criteria

1. **Given** a phone 360 to 430 px wide, **then** no screen scrolls sideways.
2. **Given** an open auction, **when** the buyer scrolls the room, **then** the current price, the countdown and the bid button stay in sight at the bottom, within reach of the thumb.
3. **Given** the seller, a visitor or a closed auction, **then** that bar shows what applies (the notice, "Ingresa para pujar" or the result) and no bid button.
4. **Given** any button, link of the bars or field on a phone, **then** it is at least 44 by 44 px.
5. **Given** the Android app, **when** the keyboard opens, **then** the amount and the bid button are visible.
6. **Given** the Android app, **when** the back button is pressed, **then** it returns to the previous screen, and it leaves the app only from the first one.
7. **Given** a phone with a notch or a gesture bar, **then** nothing is under them.
8. **Given** a tablet or a computer, **then** the design does not change.
9. **Given** the accessibility tests, **then** they pass on mobile in light and dark mode.
10. **Given** a lost connection in the room, **then** the notice and the disabled bid button are inside the bar, not only at the top of the page.
11. **Given** an auction that is closing, closed without bids, or won by another person, **then** the bar says so. Pending and declined payments stay in GPW-206, with the same bar.
12. **Given** someone who uses a keyboard, or text at 200 %, **then** the focused element is not under the bar (WCAG 2.2, 2.4.11) and the bid can still be placed.
13. **Given** the border of a field, in light or dark mode, **then** its contrast is at least 3:1 (WCAG 1.4.11).

## Contract

| Interface | Change |
|---|---|
| Screens under 768 px | New layout of the room, publish, sign-in and account |
| API | None |

## Plan

1. **Figma first.** Catalogue, room, publish, sign-in and account at 390 px, in light and dark mode, with the components that already exist. Julián approved them on 2026-12-24: [auction room](https://www.figma.com/design/wetgByWeC7KGxq3EJp7HFD?node-id=58-6448) and [the other screens](https://www.figma.com/design/wetgByWeC7KGxq3EJp7HFD?node-id=61-7872). The frame of criterion 10 is in [the changes from the review](https://www.figma.com/design/wetgByWeC7KGxq3EJp7HFD?node-id=65-9429). For criterion 11, the "Sold" bar with other words is enough.
2. `index.html`: `viewport-fit=cover`, and the header reserves the top safe area. In QA the strip of GPW-218 is above the header and reserves it instead, so it is added only once.
3. `pages/AuctionRoom.tsx` and `styles/app.css`: on phones the price, the countdown and the bid form go in a bar above the navigation. It is the same form, moved by CSS, so there is one field and one `Idempotency-Key`.
4. Touch targets of 44 px under 768 px.
5. `styles/tokens.css`: `--color-border-strong` has 2.6:1 in light mode and 2.5:1 in dark mode today. A new value solves it in every screen. Until then we do not say that we meet WCAG 2.2 AA.
6. The frames are in English and the app is in Spanish, with longer texts: the bar is checked at 360 px.
7. Android: check the keyboard and the back button on a real phone. If the default of Capacitor is not enough, add `@capacitor/app`.

**Risks:** the bar can cover content, so the page reserves its height. The error of a bid needs space inside the bar. #236 changes `app.css` too: this work starts after it is merged.

## Tasks

- [x] Frames in Figma, linked here and approved
- [x] Frame of the bar without a connection (criterion 10)
- [x] Contrast of the field borders
- [x] Safe areas and touch targets
- [x] Bar of the auction room
- [x] Lost connection inside the bar (criterion 10)
- [x] List, publish, sign-in, sign-up and account
- [x] Result in the bar (closing, without bids, won by another person) and text at 200 % (criteria 11 and 12)
- [ ] Check on a real Android phone; before and after screenshots

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 4 | Playwright at 360, 390 and 430 px: width of the page, position and size of the buttons | E2E |
| 3 | Seller, visitor, closed auction | Unit and E2E |
| 5, 6, 7 | QA APK on a real phone, with a recording | Manual |
| 8 | Screenshots at 834 and 1440 px, before and after | E2E |
| 9 | axe in both modes | E2E |
| 10, 11 | Room without a connection, closing, without bids and won by another person | Unit and E2E |
| 12 | Tab through the room at 360 px, and text at 200 % | E2E and manual |
| 13 | Contrast test of the tokens | Unit |

**Differences with the frames, for the Spanish texts:** the starting price and the closing time go one under the other, because the date does not fit in half of a 360 px screen. The border of the fields is also darker on tablet and computer (criterion 13), the only visible change there with the underlined "Ingresar" link of the sign-up.

## Out of scope

- The declined payment screens (GPW-206) and the QA banner (GPW-218).
- An iPhone app.

## Open questions for the Product Owner

- None. The Product Owner confirmed on 2026-12-24 that this is the change to make. He will show the frames to the instructor, whose opinion is not recorded yet; the code does not wait for it.
