# GPW-221 — Installers of the desktop app for Windows and macOS

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Steven Morales |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-24 (#188) |
| Jira | GPW-221 |
| Requirements | Instructor's feedback of 2026-12-22: an installer for Windows and one for macOS instead of a single `.exe` |

## Context

GPW-117 packages the desktop app as a portable `.exe` for Windows only. This task replaces it with a setup wizard and adds macOS. The app itself does not change: it still shows the build of `apps/web`.

## Acceptance criteria

1. **Given** Windows 11, **when** the setup runs, **then** the app is installed without administrator rights, opens from the Start menu, signs in and can be uninstalled.
2. **Given** a Mac, **when** the `.dmg` is opened and the app is dragged to Applications, **then** it opens and signs in.
3. **Given** the QA and the PROD app, **then** both can be installed on one computer, with their own name, icon and session.
4. **Given** a push to `test` or `main` that deploys, **then** the GitHub release has the Windows setup and the two macOS files next to the APK.
5. **Given** the Windows wizard or the macOS window, **when** it opens, **then** it shows the logo, "Grupo 2" and the four members with their roles of the current sprint.

Criterion 5 was added on 2026-12-29 at the request of Joel Paredes. It waits for the approval of the Product Owner.

## Contract

| Interface | Change |
|---|---|
| `apps/desktop/builder.*.cjs` | Shared settings, plus the app id, name and icon of QA (`com.liveauctions.desktop.qa`) and PROD (`com.liveauctions.desktop`) |
| `apps/desktop/installer/` | Texts and images of the installers ([how to change them](../../apps/desktop/README.md#look-of-the-installers)) |
| Outputs | `LiveAuctions-<env>-<version>-setup.exe`, `LiveAuctions-<env>-<version>-mac-arm64.dmg` and `-mac-x64.dmg`. The portable `.exe` is no longer built |
| `.github/workflows/ci-cd.yml` | `desktop-exe` keeps its name, because it is a required check of `test` and `main`. New job `desktop-mac`. The release waits for both |

## Decisions

- **Setup for the current user (NSIS), not for the whole computer:** it needs no administrator password. The wizard does not ask who it is for, unless an older version is installed for everybody.
- **No paid certificates:** Windows signing costs money every year and Apple's program 99 USD. Windows SmartScreen and macOS Gatekeeper show a warning the first time; `apps/desktop/README.md` explains the steps. The macOS app has an ad-hoc signature, because Apple silicon does not start unsigned code.
- **No copy of the Windows setup on the computer:** electron-builder keeps one (117 MB) for automatic updates, which are out of scope, and its uninstaller leaves it there. The setup removes it at the end.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | `scripts/check-windows-installer.ps1` installs, starts and uninstalls the app in each run, and checks that no copy of the setup stays; sign-in on a real computer | CI, manual |
| 2 | `scripts/check-mac-dmg.sh` checks both files and starts the app on Apple silicon in each run; sign-in on a real Mac. Without a Mac in the team, the sign-in is recorded as *not verified* | CI, manual |
| 3 | Install both setups on one Windows computer: sign in, place a bid and uninstall | Manual |
| 4 | Release of the next push to `test` | CI |
| 5 | Open the setup in Spanish and in English; picture of the macOS window that `desktop-mac` keeps in each run | Manual |

## Out of scope

- Automatic updates, paid signing and notarization, Linux.
