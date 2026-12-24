# GPW-232 — Mobile version that looks and works like an app

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Jhon Ávila |
| Reviewer | Julián Guevara |
| Approved by (Product Owner) and date | |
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

## Contract

| Interface | Change |
|---|---|
| Screens under 768 px | New layout of the room, publish, sign-in and account |
| API | None |

## Plan

1. **Figma first.** Catalogue, room, publish, sign-in and account at 390 px, in light and dark mode, with the components that already exist. Julián approves the frames before the code.
2. `index.html`: `viewport-fit=cover`, and the header reserves the top safe area.
3. `pages/AuctionRoom.tsx` and `styles/app.css`: on phones the price, the countdown and the bid form go in a bar above the navigation. It is the same form, moved by CSS, so there is one field and one `Idempotency-Key`.
4. Touch targets of 44 px under 768 px.
5. Android: check the keyboard and the back button on a real phone. If the default of Capacitor is not enough, add `@capacitor/app`.

**Risks:** the bar can cover content, so the page reserves its height. The error of a bid needs space inside the bar. #236 changes `app.css` too: this work starts after it is merged.

## Tasks

- [ ] Frames in Figma, linked here and approved
- [ ] Safe areas and touch targets
- [ ] Bar of the auction room
- [ ] Publish, sign-in and account
- [ ] Check on a real Android phone; before and after screenshots

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 4 | Playwright at 360, 390 and 430 px: width of the page, position and size of the buttons | E2E |
| 3 | Seller, visitor, closed auction | Unit and E2E |
| 5, 6, 7 | QA APK on a real phone, with a recording | Manual |
| 8 | Screenshots at 834 and 1440 px, before and after | E2E |
| 9 | axe in both modes | E2E |

## Out of scope

- The declined payment screens (GPW-206) and the QA banner (GPW-218).
- An iPhone app.

## Open questions for the Product Owner

- Is the bar of the auction room the change the instructor expects, together with the safe areas? Proposal: show him the Figma frames before the code.
