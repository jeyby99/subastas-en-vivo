# UI and form libraries, compared with our sign-up form

Jira: GPW-160. Spec: [GPW-160](../specs/GPW-160-ui-libraries.md). Measured on 2026-12-31 with React 19.3.1, Vite 8.4.6, Tailwind 4.3.5, Formik 2.4.9, Yup 1.7.1, Chakra UI 3.38.0, MUI 9.6.0 and React Hook Form 7.94.0.

The three versions are in [`apps/ui-lab`](../../apps/ui-lab). They have the same fields, rules and messages as the sign-up form of the web app, and they use the same Formik + Yup code, so the difference between them is the interface library.

## Size

Each row is a production build of a page with that part only (`npm run measure -w live-auctions-ui-lab`). "Added" is what it weighs over React alone, which already includes our tokens. Fonts are not counted.

| Page | JS (kB, gzip) | CSS (kB, gzip) | Added to React (kB, gzip) |
|---|---|---|---|
| React alone | 67.2 | 1.3 | 0.0 |
| React Hook Form, no styles (what the web app uses) | 79.8 | 1.3 | 12.6 |
| Formik + Yup, no styles | 91.0 | 1.3 | 23.8 |
| Formik + Yup with Tailwind | 91.8 | 2.4 | 25.7 |
| Chakra UI | 164.7 | 1.3 | 97.5 |
| MUI | 159.2 | 1.3 | 92.0 |

The Chakra UI and MUI rows include Formik + Yup. Their styles travel inside the JavaScript and are written while the page runs.

In the web app itself, adding Tailwind took the main CSS file from 7.30 to 7.80 kB (gzip).

## Lines of code

Lines that are not empty and not only a comment.

| Code | Lines |
|---|---|
| Rules and form state, shared by the three (`rules.ts`, `useSignUp.ts`) | 71 |
| Tailwind version (`FormikTailwind.tsx`) | 38 |
| Chakra UI version and its theme (`ChakraForm.tsx`) | 60 |
| MUI version and its theme (`MuiForm.tsx`) | 63 |
| The sign-up form of the web app (`SignUp` in `Auth.tsx`, with its rules) | 126 |

The last row is not a fair comparison: the form of the web app also sends the data, shows the errors of the API and has its own layout.

## Accessibility

| Check | Tailwind | Chakra UI | MUI |
|---|---|---|---|
| axe, WCAG 2.2 AA, in Chromium with the errors on screen, light and dark | No violations | No violations | No violations |
| axe in the unit tests, empty and with errors (no color contrast) | No violations | No violations | No violations |
| Each message is tied to its field (`aria-invalid`, `aria-describedby`) | Written by hand for every field | Comes with `Field` | Comes with `TextField`; written by hand for the checkbox |

Not checked: the forms with a screen reader, and with the keyboard only.

## What we had to adjust

- **Security policy.** Chakra UI and MUI use Emotion, which adds styles while the page runs. The policy of the web app (`style-src 'self'`, ADR-0004) blocks them, so they are only in `apps/ui-lab`, which allows inline styles and is not deployed.
- **Tailwind.** Without its reset, each control asks for its own border and box. It writes a CSS file at build time, so the policy does not change.
- **Chakra UI.** By default it styles `html` and every element, and its reset reaches the whole page. We removed the first and limited the second to its form.
- **MUI.** On the dark theme the border of the text fields was almost invisible with our colors, and axe did not report it. The theme sets the border from `--color-border-strong`.

## Recommendation

1. **Use Tailwind with our tokens for new elements of the web app.** It adds little and keeps the policy.
2. **Keep React Hook Form.** It works, it weighs about half as much as Formik + Yup, and the last release of Formik is from 2025-11-10, so Formik is not our choice for new forms.
3. **Do not add Chakra UI or MUI to the web app.** Each one adds more than 90 kB of compressed JavaScript to React, against 12.6 kB for React Hook Form, and both need a weaker security policy.
