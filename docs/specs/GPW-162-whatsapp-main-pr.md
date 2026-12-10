# GPW-162 — Notify the instructor on WhatsApp when a pull request to main is opened

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Avila |
| Reviewer | Steven Morales |
| Approved by (Product Owner) and date | Steven Morales, 2026-12-09 (#135) |
| Jira | GPW-162 |
| Requirements | Instructor request (optional, extra points); release flow of `docs/release/checklist.md` |

## Context

Every pull request to `main` waits for the instructor's approval at the review, and he does not read GitHub e-mail notifications. He asked for a WhatsApp message whenever one is opened, so he can review it in time.

WhatsApp does not let a program message someone who has not agreed to it (opt-in). The options checked on 2026-12-09:

| Option | What the recipient does once | Why it is or is not chosen |
|---|---|---|
| CallMeBot | Sends one activation message to the CallMeBot number and gets an API key | **Chosen for Sprint 3**: free, plain text, one HTTPS call from GitHub Actions, no template approval |
| WhatsApp Cloud API (Meta) | Their number is verified as a test recipient | The official option. It needs an approved message template and a System User token (the test token expires every 24 hours). Kept as the upgrade path |
| Twilio WhatsApp Sandbox | Sends `join <code>`, again every 3 days | The join expires after 72 hours, so it cannot run unattended |
| Automating WhatsApp Web | Nothing | Against the WhatsApp terms; the number can be banned. Rejected |

## Domain model (DDD)

Not applicable: this task adds a delivery notification, not domain behaviour.

## Acceptance criteria

1. **Given** a pull request to `main` that is opened, reopened or marked ready for review, **when** the workflow runs, **then** the recipient gets one WhatsApp message with the group, the pull request number and title, the author, the first lines of the description and the link.
2. **Given** a pull request to `dev` or `test`, or a draft pull request to `main`, **then** no message is sent.
3. **Given** the repository, its workflow files and the run logs, **then** no phone number or API key appears in them: both come from GitHub secrets, and GitHub masks them in the logs.
4. **Given** WhatsApp or CallMeBot fails, or the secrets are missing, **then** the job writes a warning in the run summary and the pull request checks stay green.
5. **Given** the test phase, **then** messages go only to Jhon's number. The instructor's number replaces it only after he agrees and sends the activation message.
6. **Given** the number and the key, **when** the same CallMeBot call is made from a terminal (before the workflow reaches `main`) or from a manual run (`workflow_dispatch`, which GitHub only offers for workflows on the default branch), **then** the message arrives, so the setup can be checked without opening a pull request to `main`.

## Contract

| Interface | Change |
|---|---|
| New workflow | `.github/workflows/notify-main-pr.yml` |
| GitHub secrets (environment `notifications`) | `WHATSAPP_PHONE` (with country code, `+593…`) and `CALLMEBOT_APIKEY`. Created by the repository admin |
| Outgoing call | `GET https://api.callmebot.com/whatsapp.php?phone=…&text=…&apikey=…`, text URL-encoded |

## Plan

| Piece | Decision |
|---|---|
| Trigger | `pull_request` with `types: [opened, reopened, ready_for_review]` and `branches: [main]`; `workflow_dispatch` for a manual test |
| Draft pull requests | Skipped with `if: github.event.pull_request.draft == false` |
| Message | Built in the job from the event: `Live Auctions (Grupo 4) · PR #<n> to main`, title, author, first 300 characters of the body, link |
| Secrets | Read only in the step that sends; passed as environment variables, never echoed |
| Failure | The send step uses `continue-on-error: true` and writes `::warning::` plus a line in `$GITHUB_STEP_SUMMARY` |
| Permissions | `permissions: {}`: the job does not need the repository token |
| Cost | Free |

## Tasks

- [x] Spec approved by the Product Owner.
- [ ] Workflow `notify-main-pr.yml` and its documentation in `docs/devops/whatsapp-notice.md`.
- [ ] Jhon activates CallMeBot on his own phone; the admin adds the two secrets.
- [ ] Manual run with a test text (criterion 6) and a screenshot of the message.
- [ ] Ask the instructor for consent; only then switch `WHATSAPP_PHONE` and `CALLMEBOT_APIKEY` to his.

## Test plan

| Criterion | Check | Type |
|---|---|---|
| 6 | PowerShell call with Jhon's number and key (`docs/devops/whatsapp-notice.md`); screenshot of the message | Manual |
| 1 | First pull request to `main` after the review (`test` → `main`); screenshot of the message and the green run | Manual |
| 2 | The workflow filter (`branches: [main]`, draft check) read in review; a pull request to `dev` shows no run | Review, manual |
| 3 | Search the run log for the number and the key | Manual |
| 4 | Run once without the secrets: green run with the warning | Manual |

## Out of scope

- The WhatsApp Cloud API with an approved template (Sprint 4, if the instructor wants the official channel).
- Messages for other events (failed deploys, releases).

## Open questions for the Product Owner

- Is CallMeBot acceptable for the course, given that its free plan is meant for personal use, with the Cloud API as the upgrade path?
