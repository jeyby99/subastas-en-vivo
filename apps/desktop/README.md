# apps/desktop

Desktop version of Live Auctions for Windows. It is an [Electron](https://www.electronjs.org) window that shows the build of [`apps/web`](../web/README.md), so the screens and business rules are the same as on the web and mobile apps.

## Run in development

From the repository root:

```powershell
npm.cmd ci
npm.cmd run build -w live-auctions-web
npm.cmd start -w live-auctions-desktop
```

The window reads `apps/web/dist`. Build the web app again after changing it.

To work against the local stack instead, run `npx turbo run dev` and then `npm.cmd run start:local -w live-auctions-desktop`. The window loads the Vite dev server (http://127.0.0.1:5173), which reloads on changes and sends `/api` and `/ws` to the local API. See [Run the full stack locally](../../README.md#run-the-full-stack-locally). Packaged executables ignore the `--dev-server` option.

## Build the executables

| Command (from the root) | Output | API used |
|---|---|---|
| `npm.cmd run package:qa -w live-auctions-desktop` | `apps/desktop/release/LiveAuctions-QA.exe` | Sample data, unless `VITE_API_MODE` and `VITE_API_BASE_URL` are set (see below) |
| `npm.cmd run package:prod -w live-auctions-desktop` | `apps/desktop/release/LiveAuctions-PROD.exe` | Same |

In CI the file name and the file properties carry the release version, for example `LiveAuctions-PROD-1.2.0.exe` (see [Versioning](../../docs/ci-cd/README.md#versioning)). Local builds keep the version of `apps/desktop/package.json`.

The data source and the API address are set when `apps/web` is built (GPW-100). CI takes them from the QA or PROD Actions variables ([API of each environment](../../docs/ci-cd/README.md#api-of-each-environment)); there are no `.env.qa` or `.env.production` files. To build against an API yourself, set `$env:VITE_API_MODE = 'http'` and `$env:VITE_API_BASE_URL` (the HTTPS address of that environment's API; QA: `https://grupo2qa.programacionwebuce.net`, PROD: `https://grupo2prod.programacionwebuce.net`) first. The executables are portable: no installation is needed.

## Security

- Context isolation and the renderer sandbox are on; Node.js integration is off.
- The app only navigates inside its own `app://web` origin (or the dev server origin with `start:local`). Links to other sites open in the system browser.
- Files are served only from the web build folder.

## Branches

The desktop app follows the same branch model as the rest of the repository: `dev` -> `test` (QA) -> `main` (PROD).
