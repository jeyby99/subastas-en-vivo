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

## Build the executables

| Command (from the root) | Output | API used |
|---|---|---|
| `npm.cmd run package:qa -w live-auctions-desktop` | `apps/desktop/release/LiveAuctions-QA.exe` | QA (`apps/web/.env.qa`) |
| `npm.cmd run package:prod -w live-auctions-desktop` | `apps/desktop/release/LiveAuctions-PROD.exe` | PROD (`apps/web/.env.production`) |

The API address of each environment is set in `apps/web` (GPW-100), so the desktop app always calls the same API as the web build it contains. The executables are portable: no installation is needed.

## Security

- Context isolation and the renderer sandbox are on; Node.js integration is off.
- The app only navigates inside its own `app://web` origin. Links to other sites open in the system browser.
- Files are served only from the web build folder.

## Branches

The desktop app follows the same branch model as the rest of the repository: `dev` -> `test` (QA) -> `main` (PROD).
