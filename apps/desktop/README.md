# apps/desktop

Desktop version of Live Auctions for Windows and macOS. It is an [Electron](https://www.electronjs.org) window that shows the build of [`apps/web`](../web/README.md), so the screens and business rules are the same as on the web and mobile apps.

## Run in development

From the repository root:

```powershell
npm.cmd ci
npm.cmd run build -w live-auctions-web
npm.cmd start -w live-auctions-desktop
```

The window reads `apps/web/dist`. Build the web app again after changing it.

To work against the local stack instead, run `npx turbo run dev` and then `npm.cmd run start:local -w live-auctions-desktop`. The window loads the Vite dev server (http://127.0.0.1:5173), which reloads on changes and sends `/api` and `/ws` to the local API. See [Run the full stack locally](../../README.md#run-the-full-stack-locally). Packaged apps ignore the `--dev-server` option.

## Install the app

Download the file of your system from the [GitHub release](https://github.com/jeyby99/subastas-en-vivo/releases) of the environment. The apps have no paid certificate ([decision](../../docs/specs/GPW-221-desktop-installers.md#decisions)), so each system asks once before it opens them. Install only files downloaded from that page.

- **Windows:** run `LiveAuctions-<env>-<version>-setup.exe`. If SmartScreen appears, choose **More info > Run anyway**. The wizard needs no administrator password and creates the Start menu and desktop shortcuts. Uninstall it from **Settings > Apps**.
- **macOS:** open `...-mac-arm64.dmg` (Apple silicon) or `...-mac-x64.dmg` (Intel) and drag the app to **Applications**. The first time macOS blocks it: open **System Settings > Privacy & Security** and choose **Open Anyway**.

QA is called "Subastas en vivo QA" and has a red QA mark on its icon. It can be installed next to PROD; each one keeps its own session.

## Look of the installers

The Windows wizard and the macOS window show the logo, the group and the team with its roles. Everything is in [`installer/`](installer):

| File | What it is |
|---|---|
| `installer.nsh` | Welcome and finish texts of the wizard, in Spanish and English, with the team |
| `sidebar.svg`, `header.svg` | Images of the wizard |
| `dmg.svg` | Background of the macOS window, with the team |

The roles change each sprint. Update `installer.nsh`, `dmg.svg` and [the landing page](../landing/src/content/team) together. After changing an `.svg`, run `node apps/desktop/installer/render-images.cjs` and commit the new images.

## Build the installers

| Command (from the root) | Output in `apps/desktop/release` |
|---|---|
| `npm.cmd run package:qa -w live-auctions-desktop` | `LiveAuctions-QA-<version>-setup.exe`; on a Mac, the two `.dmg` files |
| `npm.cmd run package:prod -w live-auctions-desktop` | The same for `LiveAuctions-PROD` |

They use sample data unless `VITE_API_MODE` and `VITE_API_BASE_URL` are set (see below). In CI the version is the one of the release (see [Versioning](../../docs/ci-cd/README.md#versioning)); local builds keep the version of `apps/desktop/package.json`. A `.dmg` can only be built on macOS.

The data source and the API address are set when `apps/web` is built (GPW-100). CI takes them from the QA or PROD Actions variables ([API of each environment](../../docs/ci-cd/README.md#api-of-each-environment)); there are no `.env.qa` or `.env.production` files. To build against an API yourself, set `$env:VITE_API_MODE = 'http'` and `$env:VITE_API_BASE_URL` (the HTTPS address of that environment's API; QA: `https://grupo2qa.programacionwebuce.net`, PROD: `https://grupo2prod.programacionwebuce.net`) first.

## Security

- Context isolation and the renderer sandbox are on; Node.js integration is off.
- The app only navigates inside its own `app://web` origin (or the dev server origin with `start:local`). Links to other sites open in the system browser.
- Files are served only from the web build folder.

## Branches

The desktop app follows the same branch model as the rest of the repository: `dev` -> `test` (QA) -> `main` (PROD).
