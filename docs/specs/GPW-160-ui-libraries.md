# GPW-160 — Tailwind with the design tokens, and the Formik, Chakra UI and MUI modules

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Avila (UX/UI + Frontend) |
| Reviewer | Steven Morales |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-30 |
| Jira | GPW-160 (US-51) |
| Requirements | Implementation Task (Tailwind, Formik, Chakra UI, MUI), Research Task Unit 1 |

## Context

The course asks us to apply the React libraries that we researched. The web app already has its own design tokens (`tokens.css`), its own styles and React Hook Form, and it works. This task adds the libraries without changing a screen that works, and compares them with what we have.

## What we tried first

On 2026-12-30, a small project with our versions of Vite (8.4.4) and React (19.3.1), built and opened under the policy of the web app (`style-src 'self'`):

| Library | Result |
|---|---|
| Tailwind 4.3.5 | Works. It writes a CSS file during the build, so the policy allows it |
| Formik 2.4.9 with Yup 1.7.1 | Works. They add no styles |
| Chakra UI 3.38.0 and MUI 9.6.0 | **No styles.** Both use Emotion, which adds the styles while the page runs, and our policy blocks them |

To allow Chakra UI and MUI in the web app we would have to accept inline styles, which makes the policy of ADR-0004 weaker. This spec does not do that.

## Acceptance criteria

1. **Given** the web app, **when** a class such as `bg-surface`, `text-ink` or `p-4` is used, **then** it takes the value of our design token, in light and dark mode.
2. **Given** the screens that exist, **when** Tailwind is added, **then** they look the same as before.
3. **Given** the comparison app, **when** someone opens it, **then** it shows the same sign-up form built three times: Formik + Yup with Tailwind, Chakra UI, and MUI.
4. **Given** each form with wrong data, **then** it shows the messages of the rules of the web app and does not send anything.
5. **Given** the web app that goes to QA and PROD, **then** it does not contain Formik, Chakra UI, MUI or Emotion, and its policy does not change.
6. **Given** the comparison document, **then** it has the size of each version, the lines of code, the accessibility result and our recommendation.

## Plan

**Tailwind in `apps/web`**

- Add `tailwindcss` and `@tailwindcss/vite`. A new `tailwind.css` maps the semantic tokens with `@theme inline`, so each class reads the CSS variable and follows the theme.
- **Two names and no `primary`.** Tailwind reads one color for `text-primary` and `bg-primary`, but we have two tokens: `ink` is `--color-text-primary` (the dark text) and `action` is `--color-action-primary` (the blue of the buttons). So the classes are `text-ink` and `bg-action`.
- Import only the theme and the utilities. The reset of Tailwind (*preflight*) stays out, because it would change the screens that exist.
- The rules of `app.css` are not in a layer, so they win over a Tailwind class on the same element. Use the classes in new elements only, and say it in a comment.
- Use it in one real element, to show it: the empty message of the auction list.

**Comparison app, `apps/ui-lab`**

- A small Vite app in the monorepo, with the three forms on one page. It runs with `npm run dev`. It has its own policy, which allows inline styles, and it is not deployed.
- It imports `tokens.css` from the web app, so the three versions use the same colors. Chakra UI and MUI get them in their themes.
- It sends no data: the button shows what it would send.

**Risks**

| Risk | What reduces it |
|---|---|
| Tailwind changes a screen | Screenshots before and after, at 360, 768 and 1280 px, in light and dark mode |
| More dependencies to update | Only `apps/ui-lab` has them. Formik had its last release on 2025-11-10, so the document says that it is not our choice for new forms |

## Tasks

- [ ] Tailwind with the tokens, and its test
- [ ] Screenshots before and after
- [ ] `apps/ui-lab` with the three forms
- [ ] Accessibility test of the three forms
- [ ] `docs/design/ui-libraries.md` with the comparison

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Computed color and space of an element, in both themes | E2E |
| 2 | Screenshots of the build before and after | E2E, manual |
| 3, 4 | Render each form, send it empty and with wrong data | Unit, E2E |
| 5 | Search the built files for the names of the libraries. The policy test does not change | Unit, CI |
| 6 | Read the document | Manual |

## Out of scope

- Moving the screens that exist to Tailwind, or their forms from React Hook Form to Formik.
- Deploying the comparison app.

## Decisions of the Product Owner

Julián Guevara, 2026-12-30, in the review of [#345](https://github.com/jeyby99/subastas-en-vivo/pull/345):

1. **The comparison app is enough** for Chakra UI, MUI and Formik. The security policy of the product does not change.
2. **It is built after the beta** that closes on 2027-01-04. If the course asks for it before, we decide again.
