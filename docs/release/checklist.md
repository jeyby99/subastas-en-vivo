# Release checklist

Run this checklist in **QA** after every deployment from `test`, and again in **PROD** after the pull request `test` -> `main` is merged. A release is accepted only when every applicable item passes in both environments.

**In PROD, only read.** A test that writes leaves its users, auctions and bids in the PROD database, so the items marked *QA only* are checked in QA, on the same code. Never run the Postman collections or the load tests in PROD.

Copy the table into a record file named `docs/release/YYYY-MM-DD-<environment>.md`, fill in the result of each item (pass, fail or n/a) and the name of the person who checked it.

If an item fails, fix it on the spot in a `hotfix/GPW-<n>-<short-name>` branch, deploy again and repeat the whole checklist.

If the new version cannot stay, or the server or its data is lost, follow the [recovery guide](recovery-guide.md).

## Release information

| Field | QA | PROD |
|---|---|---|
| Version (GitHub release) | `vX.Y.Z-qa.<run>` | `vX.Y.Z` |
| Branch and commit | `test` @ | `main` @ |
| Docker Hub images (tag and commit) | `:qa` | `:prod` |
| API Gateway URL (n/a with one instance) | | |
| Web URL | | |
| Date and time | | |
| Checked by | | |

## 1. Pipeline and images

| # | Check | QA | PROD |
|---|---|---|---|
| 1.1 | The CI run of the merged commit is green (build and tests of `apps/api` and `apps/web`) | | |
| 1.2 | New `api` and `web` images were pushed to Docker Hub with the environment tag and the commit SHA | | |
| 1.3 | The server runs the image of that commit: the deployment job ends with `Running sha-<commit>-run<run>-<attempt>, health Green` | | |
| 1.4 | The SonarCloud quality gate passed. On `main`, a failed gate stops the deployment ([guide](../ci-cd/README.md#quality-gate-before-prod)) | n/a | |

## 2. Backend, load balancer and API Gateway

QA and PROD run one instance today: Nginx receives `/api` and there is no load balancer or API Gateway. Items 2.2 and 2.3 start with the environments of two instances (GPW-200, GPW-201).

| # | Check | QA | PROD |
|---|---|---|---|
| 2.1 | `GET /health/api` returns `{"status":"UP"}`: the API and its database. If it returns a web page, the version is older than this address (1.1.0 is) | | |
| 2.2 | The API targets are healthy in the load balancer target group | n/a | n/a |
| 2.3 | With two instances: a bid in one instance is seen at once in the other, and stopping one does not stop the auctions | n/a | n/a |
| 2.4 | `GET /api/auctions` returns the auction list | | |
| 2.5 | `GET /api/auctions/{id}` returns the detail; an unknown id returns `404 NOT_FOUND` | | |
| 2.6 | `POST /api/auctions` with invalid data returns `400 VALIDATION_ERROR` (needs a signed-in user) | | QA only |
| 2.7 | Database migrations were applied without errors (API startup log) | | |
| 2.8 | The full flow of Postman passes (GPW-220), with 6.5 seconds between requests: `--delay-request 6500` | | QA only |
| 2.9 | Payments, where they are on: a card is registered and charged, and a declined charge can be paid with another card ([test cards](../../infra/beanstalk/README.md#testing-the-alarms-of-gpw-91-in-qa)) | | QA only |

## 3. Web app

| # | Check | QA | PROD |
|---|---|---|---|
| 3.1 | The web URL opens, shows the auction list from the API, and the footer shows the version of the release | | |
| 3.2 | Opening an auction shows its detail | | |
| 3.3 | Mobile (390 px), tablet (834 px) and desktop (1440 px) layouts display correctly | | |
| 3.4 | The browser console shows no errors | | |

## 4. Mobile app (Android)

| # | Check | QA | PROD |
|---|---|---|---|
| 4.1 | The APK of the environment installs on an Android phone | | |
| 4.2 | The app lists the auctions from the API of the same environment, not the sample data | | |
| 4.3 | Opening an auction shows its detail | | |

## 5. Desktop app (Windows and macOS)

| # | Check | QA | PROD |
|---|---|---|---|
| 5.1 | `LiveAuctions-<environment>-<version>-setup.exe` installs on Windows without administrator rights, opens from the Start menu and can be uninstalled | | |
| 5.2 | The app lists the auctions from the API of the same environment, not the sample data | | |
| 5.3 | A link to another site opens in the system browser, not inside the app | | |
| 5.4 | The two `.dmg` files for macOS are in the release, and their CI job is green (nobody in the team has a Mac) | | |

## 6. Security

| # | Check | QA | PROD |
|---|---|---|---|
| 6.1 | The API accepts requests only from the web, mobile and desktop origins of the environment (CORS). **The page of the domain can sign in:** the `OPTIONS` request of ["Check them"](../../infra/beanstalk/README.md#check-them) returns `200`, and `403` with another origin | | |
| 6.2 | No secret (database password, JWT secret, AWS or Docker Hub keys) is in the repository or in the images | | |
| 6.3 | QA and PROD use different secrets and different databases | | |
| 6.4 | Only the web container has a public port, 80. With two instances: only the load balancer reaches them (security group) | | |
| 6.5 | Request limits (GPW-226): the 11th write within one minute from one computer returns `429 TOO_MANY_REQUESTS` with `Retry-After`; the limits are the defaults, or the classroom values (QA only, raised after the `429` was shown, set back the same day) with the dates they were raised and set back | | QA only |
| 6.6 | `http://` goes to HTTPS, the answer has HSTS, and `/api/docs` asks for its password (QA) or returns `404` (PROD) | | |

## Sign-off

| Environment | Result | Product Owner | Date |
|---|---|---|---|
| QA | | | |
| PROD | | | |
