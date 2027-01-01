# UI lab (GPW-160)

The sign-up form of the web app, built again with other React libraries to compare them. It sends no data and it is not deployed: Chakra UI and MUI need inline styles, which the policy of `apps/web` blocks.

```bash
npm run dev -w live-auctions-ui-lab     # http://127.0.0.1:5174
npm test -w live-auctions-ui-lab
npm run measure -w live-auctions-ui-lab   # the numbers of the comparison
npm run build -w live-auctions-ui-lab && (cd apps/ui-lab && npx playwright test)   # WCAG in a browser
```

Every version uses the same Formik + Yup rules (`src/rules.ts`, `src/useSignUp.ts`), so only the look changes. The comparison is in [docs/design/ui-libraries.md](../../docs/design/ui-libraries.md). To add a version, write the component and list it in `src/versions.ts`: the tests run for each entry.
