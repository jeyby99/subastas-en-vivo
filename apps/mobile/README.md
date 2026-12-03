# apps/mobile

Android version of Live Auctions. It is a [Capacitor](https://capacitorjs.com) app that shows the build of [`apps/web`](../web/README.md), so the screens and business rules are the same as on the web and desktop apps. There are no screens of its own.

## Build the APKs

The CI/CD pipeline builds both APKs on every push and pull request (job `android-apk`). Open the run in GitHub Actions and download the artifact `android-apk-qa` or `android-apk-prod`.

To build them yourself you need Node.js 24, JDK 21 and the Android SDK (Android Studio installs it). From the repository root:

| Commands | Output | API used |
|---|---|---|
| `npm.cmd run sync:qa -w live-auctions-mobile`, then in `apps/mobile/android`: `.\gradlew.bat assembleDebug -PliveAuctionsEnv=qa` | `app/build/outputs/apk/debug/app-debug.apk`, app "Subastas QA" (`com.liveauctions.mobile.qa`) | QA (`apps/web/.env.qa`) |
| `npm.cmd run sync:prod -w live-auctions-mobile`, then in `apps/mobile/android`: `.\gradlew.bat assembleDebug -PliveAuctionsEnv=prod` | same path, app "Subastas en vivo" (`com.liveauctions.mobile`) | PROD (`apps/web/.env.production`) |

`sync:qa` and `sync:prod` build `apps/web` in the matching Vite mode and copy `apps/web/dist` into the Android project. The API address of each environment is set in `apps/web` (GPW-100), so the app always calls the same API as the web build it contains. `npm.cmd run open -w live-auctions-mobile` opens the project in Android Studio.

The QA and PROD apps have different ids, so both can be installed on the same phone.

## Run against the local stack

For development on the Android emulator, `npm.cmd run sync:local -w live-auctions-mobile` and `.\gradlew.bat assembleDebug -PliveAuctionsEnv=local` build the app "Subastas Local" (`com.liveauctions.mobile.local`). It loads the Vite dev server of your computer (`http://10.0.2.2:5173`, or `LIVE_AUCTIONS_DEV_URL`), which sends `/api` and `/ws` to the local API. Steps in [Run the full stack locally](../../README.md#run-the-full-stack-locally).

## Install on a phone

1. Download the APK on the phone, or copy it there.
2. Allow installing apps from that source when Android asks.
3. Open the APK and install it.

These are debug builds, signed with a debug key: they are for QA and the demo, not for Google Play.

## Security

- The app loads only its own files from `https://localhost` inside the app. That is a secure context, so the Web Crypto APIs of the web app are available.
- Mixed content is off: the app cannot call an API over plain `http://`. The QA and PROD API must use HTTPS (API Gateway).
- Cleartext traffic is off in the QA and PROD apps. Only the local variant (`-PliveAuctionsEnv=local`) allows plain `http`, to reach the Vite dev server on your computer.

## Branches

The Android app follows the same branch model as the rest of the repository: `dev` -> `test` (QA) -> `main` (PROD).
