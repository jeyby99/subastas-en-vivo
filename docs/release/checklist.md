# Release checklist

Run this checklist in **QA** after every deployment from `test`, and again in **PROD** after the pull request `test` -> `main` is merged. A release is accepted only when every applicable item passes in both environments.

Copy the table into a record file named `docs/release/YYYY-MM-DD-<environment>.md`, fill in the result of each item (pass, fail or n/a) and the name of the person who checked it.

If an item fails, fix it on the spot in a `hotfix/GPW-<n>-<short-name>` branch, deploy again and repeat the whole checklist.

If the new version cannot stay, or the server or its data is lost, follow the [recovery guide](recovery-guide.md).

## Release information

| Field | QA | PROD |
|---|---|---|
| Version (GitHub release) | `vX.Y.Z-qa.<run>` | `vX.Y.Z` |
| Branch and commit | `test` @ | `main` @ |
| Docker Hub images (tag and commit) | `:qa` | `:prod` |
| API Gateway URL | | |
| Web URL | | |
| Date and time | | |
| Checked by | | |

## 1. Pipeline and images

| # | Check | QA | PROD |
|---|---|---|---|
| 1.1 | The CI run of the merged commit is green (build and tests of `apps/api` and `apps/web`) | | |
| 1.2 | New `api` and `web` images were pushed to Docker Hub with the environment tag and the commit SHA | | |
| 1.3 | The server runs the image of that commit (`docker compose ps` shows the new image) | | |

## 2. Backend, load balancer and API Gateway

| # | Check | QA | PROD |
|---|---|---|---|
| 2.1 | `GET <API Gateway>/api/actuator/health` returns `UP` | | |
| 2.2 | The API target is healthy in the load balancer target group | | |
| 2.3 | Not applicable while QA and PROD run one API replica (GPW-98, until the shared broker of Sprint 3) | n/a | n/a |
| 2.4 | `GET /api/auctions` returns the auction list | | |
| 2.5 | `GET /api/auctions/{id}` returns the detail; an unknown id returns `404 NOT_FOUND` | | |
| 2.6 | `POST /api/auctions` with invalid data returns `400 VALIDATION_ERROR` | | |
| 2.7 | Database migrations were applied without errors (API startup log) | | |

## 3. Web app

| # | Check | QA | PROD |
|---|---|---|---|
| 3.1 | The web URL opens over the load balancer and shows the auction list from the API | | |
| 3.2 | Opening an auction shows its detail | | |
| 3.3 | Mobile (390 px), tablet (834 px) and desktop (1440 px) layouts display correctly | | |
| 3.4 | The browser console shows no errors | | |

## 4. Mobile app (Android)

| # | Check | QA | PROD |
|---|---|---|---|
| 4.1 | The APK of the environment installs on an Android phone | | |
| 4.2 | The app lists the auctions from the API Gateway of the same environment | | |
| 4.3 | Opening an auction shows its detail | | |

## 5. Desktop app (Windows)

| # | Check | QA | PROD |
|---|---|---|---|
| 5.1 | `LiveAuctions-<environment>-<version>-setup.exe` installs on Windows without administrator rights, opens from the Start menu and can be uninstalled | | |
| 5.2 | The app lists the auctions from the API Gateway of the same environment | | |
| 5.3 | A link to another site opens in the system browser, not inside the app | | |

## 6. Security

| # | Check | QA | PROD |
|---|---|---|---|
| 6.1 | The API accepts requests only from the web, mobile and desktop origins of the environment (CORS) | | |
| 6.2 | No secret (database password, JWT secret, AWS or Docker Hub keys) is in the repository or in the images | | |
| 6.3 | QA and PROD use different secrets and different databases | | |
| 6.4 | Only the load balancer can reach the API containers (security group) | | |
| 6.5 | Request limits (GPW-226): the 11th write within one minute from one computer returns `429 TOO_MANY_REQUESTS` with `Retry-After`; the limits are the defaults, or the classroom values (QA only, raised after the `429` was shown, set back the same day) with the dates they were raised and set back | | |

## Sign-off

| Environment | Result | Product Owner | Date |
|---|---|---|---|
| QA | | | |
| PROD | | | |
