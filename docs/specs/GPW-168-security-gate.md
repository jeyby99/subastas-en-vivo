# GPW-168 — Stop the PROD deployment when the SonarCloud quality gate fails

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Steven Morales |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-24 (#195) |
| Jira | GPW-168, story US-01b (split from GPW-59) |
| Requirements | NFR-030, NFR-031 |

## Context

The pipeline analyses every push with SonarCloud, but `publish-image` did not depend on that job. A commit on `main` with an open vulnerability could reach PROD if the tests passed. The Trivy scan of the images already stops a critical vulnerability in a package; this task adds the same rule for our own code.

## Acceptance criteria

1. **Given** the quality gate fails on a commit of `main`, **when** the pipeline runs, **then** no image is published and the PROD deployment does not start.
2. **Given** the quality gate passes, **when** the pipeline runs on `main`, **then** PROD is deployed as today, after the approval of the `production` environment.
3. **Given** SonarCloud does not answer or is not configured, **when** the pipeline runs on `main`, **then** the run fails with a clear message.
4. **Given** a push to `test`, **when** the scan fails, **then** QA is still deployed and the run shows a warning.

## Contract

| Interface | Change |
|---|---|
| `.github/workflows/ci-cd.yml`, job `sonarcloud` | On `main`: `sonar.qualitygate.wait=true`, and missing settings are an error. On `test`: a failed scan is a warning |
| `.github/workflows/ci-cd.yml`, job `publish-image` | Needs `sonarcloud`. `deploy-prod-beanstalk` and `release-apps` already depend on `publish-image` |

## Plan

- The scanner waits up to 5 minutes for the gate. It normally answers before the E2E tests end, so the release takes no longer.
- **Alternative considered:** a separate job that asks the SonarCloud API for the gate. Rejected: more code and one more place that uses the token, for the same result.
- **Risk:** the gate includes 80% coverage on new code, so it can stop a release without a security problem. The pull request to `main` shows the gate before the merge.

## Tasks

- [x] Change both jobs and the guides
- [x] Check the gate in the pull request to `test` before 2026-12-31, so there is time to add tests. It passed in #330: 92.4% of coverage in the new code, 0 new issues
- [ ] Record the first run on `main` with the gate active

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Review of `needs`; confirm on the first failed gate. We do not break `main` on purpose | Manual |
| 2 | First push to `main` after this change | Manual |
| 3 | The settings step run in Bash without the variables, on `main` and on another branch | Script |
| 4 | Review of `continue-on-error`; the next push to `test` still deploys QA | Manual |

## Out of scope

- Requiring the gate to merge a pull request.
- Changing the conditions of the gate.
- Analysing `apps/api` with SonarCloud: today it only reads `apps/web/src`.

## Open questions for the Product Owner

- None.
