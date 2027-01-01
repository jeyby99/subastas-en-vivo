# apps/mobile

Android version of Live Auctions. It is a [Capacitor](https://capacitorjs.com) app that shows the build of [`apps/web`](../web/README.md), so the screens and business rules are the same as on the web and desktop apps. There are no screens of its own.

## Build the APKs

The CI/CD pipeline builds both APKs on every push and pull request (job `android-apk`). Open the run in GitHub Actions and download the artifact `android-apk-qa` or `android-apk-prod`.

| APK | Build type | Signed with |
|---|---|---|
| `LiveAuctions-QA-<version>.apk` | debug | the Android debug key of the CI runner |
| `LiveAuctions-PROD-<version>.apk` | release (minified, not debuggable) | the release key on pushes to `test` and `main`; a throwaway key made in the job on pull requests and `dev` (see [Release signing](#release-signing)) |

The version in the name is the release version (`1.2.0` for PROD, `1.2.0-qa.<run>` for QA, see [Versioning](../../docs/ci-cd/README.md#versioning)). It is also the `versionName` of the app, and `versionCode` is `MAJOR * 1000000 + MINOR * 1000 + PATCH`, so a newer release installs over an older one. Local builds without `-PliveAuctionsVersionName` and `-PliveAuctionsVersionCode` get `0.0.0` and `1`.

Every PROD APK goes through `apksigner verify --print-certs`. The job summary shows which key signed it and the SHA-256 of its certificate.

To build them yourself you need Node.js 24, JDK 21 and the Android SDK (Android Studio installs it). From the repository root:

| Commands | Output | API used |
|---|---|---|
| `npm.cmd run sync:qa -w live-auctions-mobile`, then in `apps/mobile/android`: `.\gradlew.bat assembleDebug -PliveAuctionsEnv=qa` | `app/build/outputs/apk/debug/app-debug.apk`, app "Subastas QA" (`com.liveauctions.mobile.qa`) | Sample data, unless `VITE_API_MODE` and `VITE_API_BASE_URL` are set (see below) |
| `npm.cmd run sync:prod -w live-auctions-mobile`, then in `apps/mobile/android`: `.\gradlew.bat assembleDebug -PliveAuctionsEnv=prod` | same path, app "Subastas en vivo" (`com.liveauctions.mobile`) | Same |

`sync:qa` and `sync:prod` build `apps/web` in the matching Vite mode and copy `apps/web/dist` into the Android project. The data source and the API address are set when `apps/web` is built (GPW-100). CI takes them from the QA or PROD Actions variables ([API of each environment](../../docs/ci-cd/README.md#api-of-each-environment)); there are no `.env.qa` or `.env.production` files. To build against an API yourself, set `$env:VITE_API_MODE = 'http'` and `$env:VITE_API_BASE_URL` (the HTTPS address of that environment's API; QA: `https://grupo2qa.programacionwebuce.net`, PROD: `https://grupo2prod.programacionwebuce.net`) first. `npm.cmd run open -w live-auctions-mobile` opens the project in Android Studio.

The QA and PROD apps have different ids, so both can be installed on the same phone.

## Run against the local stack

For development on the Android emulator, `npm.cmd run sync:local -w live-auctions-mobile` and `.\gradlew.bat assembleDebug -PliveAuctionsEnv=local` build the app "Subastas Local" (`com.liveauctions.mobile.local`). It loads the Vite dev server of your computer (`http://10.0.2.2:5173`, or `LIVE_AUCTIONS_DEV_URL`), which sends `/api` and `/ws` to the local API. Steps in [Run the full stack locally](../../README.md#run-the-full-stack-locally).

## Install on a phone

1. Download the APK on the phone, or copy it there.
2. Allow installing apps from that source when Android asks.
3. Open the APK and install it.

The QA APK is a debug build, for QA and the demo. The PROD APK of a `vX.Y.Z` release is a release build signed with the project's release key, so a newer PROD APK installs over an older one. If you installed a PROD APK signed with another key (an older debug build, or one from a pull request), uninstall it first.

## Check the app on an emulator or a phone

Pull requests that change `apps/mobile` open the app on an Android emulator ([`android-emulator.yml`](../../.github/workflows/android-emulator.yml)). The tests in `e2e/` check what a browser does not have: the bars of the phone in light and dark mode, the keyboard, the back button and a lost connection. The screenshots are the artifact `android-emulator-screens` of the run. To run it for another branch, use **Run workflow** in the Actions tab.

To run the tests on your own phone, turn on USB debugging, connect it and, after building the QA APK:

```powershell
$env:APK = 'apps/mobile/android/app/build/outputs/apk/debug/app-debug.apk'
$env:APP_VERSION = '1.2.0-qa.0'   # the VITE_APP_VERSION of that build
npx.cmd playwright test -c apps/mobile/playwright.config.ts -g "bars|button|connection, and"
```

`adb` must be in the `PATH`. The tests uninstall the QA app first, so its data on that phone is lost, and they need the sample data (`VITE_API_MODE=mock`, the default). The test of the last list is left out here: it needs a second APK, `API_APK`, built as the workflow does.

## Release signing

GPW-125, OWASP A08 ([`docs/security/owasp.md`](../../docs/security/owasp.md#a08-software-or-data-integrity-failures)). The release keystore exists only on the machine of the person who created it, in their password manager, and in four GitHub secrets. It is never committed: `.gitignore` blocks `*.jks`, `*.keystore` and `*.p12`.

`app/build.gradle` reads these values from environment variables, or from Gradle properties with the same names:

| Name | Value |
|---|---|
| `ANDROID_KEYSTORE_FILE` | Path to the keystore file (CI decodes it into a temporary file) |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Alias of the key in the keystore |
| `ANDROID_KEY_PASSWORD` | Key password (for a PKCS12 keystore, the same as the keystore password) |

If any of them is missing, `assembleRelease` still works but leaves an unsigned APK (`app-release-unsigned.apk`).

In CI (job `android-apk`, PROD leg):

| Run | Key |
|---|---|
| Push to `test` or `main`, secrets set | Release key from the secrets below |
| Push to `test` or `main`, secrets missing | Throwaway key, with a warning in the run. The job does not fail |
| Pull request, push to `dev`, manual run | Throwaway key made in the job and deleted after the build, with a notice |

The secrets are passed only to the build step of the PROD leg on pushes to `test` and `main`, never to pull requests or `dev`. The decoded keystore is a temporary file that is deleted when the step ends.

### Create the key and the secrets (once, repository admin)

Run these commands on your own machine, in PowerShell, with the GitHub CLI signed in to an account that can manage the repository's secrets. Type the passwords only when the tools ask for them: never on the command line, in a file of the repository, or in a chat.

1. Create the keystore. `keytool` (from JDK 21) asks for the password twice:

   ```powershell
   keytool -genkeypair -v -keystore "$HOME\live-auctions-release.jks" -storetype PKCS12 -alias live-auctions -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Live Auctions"
   ```

2. Keep a backup of `live-auctions-release.jks` and its password in the team's password manager. If the key is lost, installed PROD apps cannot be updated: users must uninstall and install again.

3. Add the four secrets. The two password commands prompt for the value without showing it; type the keystore password both times:

   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\live-auctions-release.jks")) | gh secret set ANDROID_KEYSTORE_BASE64 --repo jeyby99/subastas-en-vivo
   ```

   ```powershell
   gh secret set ANDROID_KEYSTORE_PASSWORD --repo jeyby99/subastas-en-vivo
   ```

   ```powershell
   gh secret set ANDROID_KEY_ALIAS --repo jeyby99/subastas-en-vivo --body live-auctions
   ```

   ```powershell
   gh secret set ANDROID_KEY_PASSWORD --repo jeyby99/subastas-en-vivo
   ```

4. Check that the four names are listed (values are never shown):

   ```powershell
   gh secret list --repo jeyby99/subastas-en-vivo
   ```

5. After the next push to `test`, open the `Android - build the PROD APK` job: the summary must say `Key: release` and show the SHA-256 of the certificate. Write that fingerprint down; every later PROD APK must show the same one. To read it from the keystore on your machine: `keytool -list -v -keystore "$HOME\live-auctions-release.jks" -alias live-auctions`.

To rotate the key, repeat steps 1 to 4 with a new file. PROD apps signed with the old key must be uninstalled once.

### Build a signed release APK locally

Set the four values for the current PowerShell 7 session only (`Read-Host -MaskInput` hides the password), then build:

```powershell
$env:ANDROID_KEYSTORE_FILE = "$HOME\live-auctions-release.jks"; $env:ANDROID_KEY_ALIAS = "live-auctions"; $env:ANDROID_KEYSTORE_PASSWORD = Read-Host -MaskInput "Keystore password"; $env:ANDROID_KEY_PASSWORD = $env:ANDROID_KEYSTORE_PASSWORD
```

From the repository root: `npm.cmd run sync:prod -w live-auctions-mobile`, then in `apps/mobile/android`: `.\gradlew.bat assembleRelease -PliveAuctionsEnv=prod`. The APK is `app/build/outputs/apk/release/app-release.apk`. Check it with `apksigner verify --print-certs` (in `build-tools` of the Android SDK).

## Security

- The app loads only its own files from `https://localhost` inside the app. That is a secure context, so the Web Crypto APIs of the web app are available.
- Mixed content is off: the app cannot call an API over plain `http://`. The QA and PROD API must use HTTPS (API Gateway).
- The PROD APK is a signed, non-debuggable release build, and CI checks its signature (see [Release signing](#release-signing)).
- Cleartext traffic is off in the QA and PROD apps. Only the local variant (`-PliveAuctionsEnv=local`) allows plain `http`, to reach the Vite dev server on your computer.

## Branches

The Android app follows the same branch model as the rest of the repository: `dev` -> `test` (QA) -> `main` (PROD).
