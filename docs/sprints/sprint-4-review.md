# Sprint 4 review: result of each item

Sprint *Sprint 4 - Charging in QA and release readiness*, 2026-12-13 to 2026-12-17. Prepared by the Product Owner for GPW-176.

**Status of this document: draft of 2026-12-17 at noon, before the review of 18:00.** It uses the pull requests and Jira as they were at that time. The results marked *Pending* are filled in at the review, with their evidence.

Rules:
- An item is accepted only with evidence for every criterion. No criterion is reduced without a dated decision of the Product Owner.
- Stories also need the instructor's approval of a pull request `test` → `main`.
- The stories owned by Jhon (GPW-60, GPW-62, GPW-72) are accepted or not by Steven in GPW-129, not by their owner.

## Sprint goal

> In QA, when an auction closes with bids, the winner is charged through Stripe test mode and the result shows on web, Android and Windows against the real API; errors reach Sentry and Swagger UI answers with its own login. The release checklist has passed before the pull request to main, and Sprint 3 is closed with an explicit decision on every item.

**On 2026-12-17 at noon the goal is not met yet.** The code of GPW-170 is in `dev` and QA has its properties (GPW-171). Missing: the promotion of `dev` to `test`, the checks in QA and the release checklist (GPW-175).

## Stories

| Story | Result on 2026-12-17, noon | Evidence and what is missing |
|---|---|---|
| GPW-59 US-01 Delivery pipeline | *Pending* | The missing criterion, AC2, is now on: `dev` needs one approval since 2026-12-15 (GPW-174). Missing: the result recorded in GPW-129 and the instructor's approval. |
| GPW-60 US-02 Create an account | *Pending* | Proposed as Met in the [Sprint 3 review](sprint-3-review.md). Missing: the result recorded by Steven and the instructor's approval. |
| GPW-62 US-04 Validate the token | *Pending* | As GPW-60, plus AC2 (expired or altered token) seen in QA. |
| GPW-72 US-14 Place a bid | *Pending* | As GPW-60, plus AC1 (the bid shows as pending) seen in QA. |
| GPW-81 US-23 Automatic closing | *Pending* | AC1 has to be seen in QA: an auction closes with no client connected. |
| GPW-82 US-24 Single winner | *Pending* | Proposed as Met. Missing: the instructor's approval. |
| GPW-83 US-25 Closed status and final price | *Pending* | Already *Listo* in Jira. GPW-129 still has to record its final result. |
| GPW-84 US-26 Automatic charge | *Pending* | The charge needs the promotion to `test` to work in QA. AC4 (the declined-charge process) is not built, so the story cannot be fully accepted in this sprint. |

## Tasks

| Task | Owner | Result on 2026-12-17, noon | Evidence and what is missing |
|---|---|---|---|
| GPW-129 Accept the Sprint 3 stories | Steven | *Pending* | The proposals are in the Sprint 3 review (#141, #145). Missing: the final result of each story, after GPW-175. |
| GPW-140 GitHub releases | Jhon | *Pending* | `v1.0.0` is published with the APK and the Windows app. The rule for stable releases is documented (#165). Missing: `v1.1.0`, only after the checklist passes in QA and the instructor approves. |
| GPW-169 As-built architecture | Jhon | *Pending* (*Listo* in Jira, ready for acceptance) | #146, merged on 2026-12-14: `docs/architecture/as-built.md` with 8 diagrams. |
| GPW-170 Charging, Sentry, Swagger and the real API in QA | Julián | *Pending* | Spec approved (#163) and code merged to `dev` (#167). Missing: the web Sentry variable (`VITE_SENTRY_DSN_QA`), the promotion to `test` and the checks in QA. |
| GPW-171 QA properties | Jhon | *Pending* | The 7 properties are set in `live-auctions-api-qa` since 2026-12-17; names and formats checked without reading the values, and `/health` and `/api/auctions` answer 200. Missing: the review by Julián. |
| GPW-172 Scrum events and records | Julián | *Pending* | Sprint record in Confluence. Missing: the review and the retrospective. |
| GPW-173 Release 1.0.0 in PROD | Joel | **Partially accepted** (decision 1) | Run `49017086597` is green, `v1.0.0` is published and PROD ran only approved code. Criterion 2 is not met: the web app does not show its version. Missing: the PROD screenshot and the merge of the record (#158). |
| GPW-174 Tech Lead review | Joel | *Pending* (*Listo* in Jira, ready for acceptance) | Reviews and merges of 2026-12-15 and 2026-12-16; `dev` is protected. |
| GPW-175 Release checklist in QA | Steven | *Pending* | Waits for the promotion to `test`. |
| GPW-176 Backlog, specs and this review | Jhon | *Pending* | Specs of GPW-170 and GPW-167 approved (#163, merged on 2026-12-16). The backlog is ordered (decision 4). Missing: the final version of this document. |
| GPW-196 QA and PROD with a fixed IP | Jhon | *Pending* | #157, merged on 2026-12-16. Both environments run with their own IP. The budget alert of USD 50 a month is set and its e-mail address is verified, and both addresses are in the instructor's workbook (2026-12-17). Missing: the first run of the new deployment jobs. |

### Cloud platforms practice (GPW-177)

The practice of the Cloud Computing course shares the sprint but not its goal. Its evidence is in the repository `UCE-Cloud-Lab-2026/cloud-platforms-practice`. GPW-182 to GPW-187, GPW-189, GPW-194 and GPW-195 are *Listo* in Jira. GPW-178 to GPW-181, GPW-188 and GPW-190 to GPW-193 are *En curso*. Jhon confirmed the submission of the report to uvirtual (GPW-191). Heroku (GPW-190) was only built and run on a computer: it has no public QA or PROD, so its criteria are not met.

## Work outside the sprint plan

| Jira | Work | State |
|---|---|---|
| GPW-167 | Swagger UI stays off in PROD until HTTPS | #155, merged on 2026-12-16 |
| GPW-162 | WhatsApp notice when a pull request to `main` is opened | #139, merged on 2026-12-16 |
| GPW-121 | PROD over HTTPS with HSTS | #162, approved, with conflicts to resolve |
| GPW-76, GPW-77 | Reason of a failed bid, and bid status | #159 and #160, approved, not merged |
| GPW-78 | Lost connection | #161, in review |
| GPW-197 | Version on screen | Spec approved (#166), code in review (#169) |

## Decisions of the Product Owner

1. **2026-12-16, GPW-173 criterion 2.** The web app of 1.0.0 does not show its version. The criterion is not dropped: the version has to be on screen in v1.1.0. Release 1.0.0 stays as it is, with the deviation in its record.
2. **2026-12-16, GPW-170.** Spec approved. The GPW-133 integration test is enough for the failed-payment path of that task. The criteria of US-26 do not change.
3. **2026-12-16, GPW-167.** Spec approved on the condition that Swagger UI stays off in PROD until it is served over HTTPS (GPW-121).
4. **2026-12-16, GPW-176.** Order of the backlog, applied in Jira:

| Order | Group | Items |
|---|---|---|
| 1 | Base of v1.1.0: HTTPS, version on screen, security scan that stops the deployment | GPW-121, GPW-197, GPW-168 |
| 2 | Bidding experience: failed bid, bid status, lost connection | GPW-76, GPW-77, GPW-78 |
| 3 | Being allowed to bid: payment card and ineligible bids | GPW-66, GPW-73 |
| 4 | When the payment fails: notice, block, next bidder, no sale, penalty, record | GPW-85, GPW-86, GPW-88, GPW-89, GPW-87, GPW-90 |
| 5 | Stories already started: sign-in, publish an item, live price, simultaneous bids | GPW-61, GPW-65, GPW-75, GPW-74 |
| 6 | The rest, in the order it had: improvements, audit, backups and course requirements | GPW-67 and the following |

## Result of the review

To be filled in on 2026-12-17: the final result of each item, who checked it, and the items that go to Sprint 5.
