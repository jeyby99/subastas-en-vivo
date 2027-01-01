# Sprint 5 review: result of each item

Sprint *Sprint 5 - Beta release*, 2026-12-21 to 2027-01-04. Prepared by the Product Owner for GPW-208.

**Status of this document: draft, 2027-01-01.** It shows what Jira and GitHub say on this day. Each table has the result that the Product Owner **proposes**. Nothing is accepted yet: the final results go in [Result of the review](#result-of-the-review), on 2027-01-04.

Rules, the same as in Sprint 4:

- An item is accepted only with evidence for every criterion. No criterion is reduced without a dated decision of the Product Owner.
- *Merged into `dev`* is not *checked in QA*. The tables say which one it is.
- The Product Owner owns some of these items. Another member accepts them.

| Environment | Version | What it has |
|---|---|---|
| QA | `1.1.1-qa.1060`, since 2027-01-01 (#383) | Everything that was in `dev`, also the first versions, which are turned off. **The number is wrong:** it must be 1.2.0. #401 corrects it, and #400 corrects two faults of the Android app. Both are in `dev` and need one more promotion |
| PROD | `1.1.0`, since 2026-12-17 | Nothing of Sprint 5. The pull request to `main` is not open yet |

**The sprint in numbers:** 102 issues. 53 are *Listo*, and 49 are open: Jhon 22, Joel 16, Julián 7 and Steven 4.

## Sprint goal

> Live Auctions reaches its beta: QA and PROD run highly available behind an API Gateway and a load balancer on the instructor's domains, a declined charge follows its process, the remaining course requirements work in a first version, and the Astro landing page is delivered on 23/12.

| Part of the goal | State on 2027-01-01 |
|---|---|
| High availability, API Gateway and load balancer | **Not met yet.** The code and the scripts are in `dev`. Nothing has been created in AWS: GPW-200 (QA) and GPW-201 (PROD) are *Por hacer* |
| A declined charge follows its process | **In QA, not checked there with a declined card.** On 2026-12-31, QA did not have the publishable key of Stripe, so nobody could register a card |
| The remaining course requirements | **In part.** On 2026-12-24, seven had not started. Five of them have a first version now: language model, n8n, RAG, WebAssembly and embeddings. High availability and microfrontends do not. See the next table |
| The landing page on 23/12 | **Delivered.** GPW-210 to GPW-213, GPW-224 and GPW-243 are *Listo* |

## Course requirements that were not complete

The numbers are the ones of the instructor's workbook. The others were complete on 2026-12-24.

| Requirement | State on 2027-01-01 | Where |
|---|---|---|
| 3 Roles | Buyer and seller work in QA. The administrator has two routes, only to read, in the local stack | GPW-146 |
| 4 Microfrontends | Spec approved, no code. Built after the beta | GPW-145: #346 |
| 5 Cloudflare, Keycloak and CORS | Cloudflare and CORS work in QA. Keycloak works in the local stack | GPW-146, GPW-147 |
| 7 Payments | Charges work in QA in test mode. The buyer's own card waits for its check | GPW-237, GPW-66 |
| 11 Four databases, with a cache and a document one | PostgreSQL with its read replica, Valkey, MongoDB and the vector database work in the local stack. QA has only PostgreSQL | GPW-227, GPW-148, GPW-149, GPW-153 |
| 12 API Gateway, 13 load balancer, 17 high availability | Scripts in `dev`. Nothing runs in QA or PROD | GPW-200, GPW-201 |
| 16 Monitoring and alerts | Sentry works in QA. Site24x7 watches QA and PROD with four monitors. The e-mail alarms are not on in AWS | GPW-222, GPW-91, GPW-127 |
| 19 Language model, 21 RAG, 25 embeddings | Work in the local stack, with the real provider | GPW-153: #370 |
| 20 n8n | Works in the local stack, with a mailbox for tests | GPW-154, GPW-85 |
| 24 WebAssembly | In QA. The measure on a phone is missing | GPW-155: #265 |
| 26 OWASP | In part. The record is [owasp.md](../security/owasp.md) | GPW-121, GPW-127, GPW-168 |
| Optional: Next.js | Spec approved, no code. Built after the beta | GPW-159: #388 |

## *Listo*: proposed as accepted

### In QA

| Item | Owner | Evidence | To say in the review |
|---|---|---|---|
| GPW-84 Automatic charge | Julián | #330. On 2026-12-30 the winner was charged the final price in QA | The buyer of that check had no card of their own. See [the check of the card](#what-has-to-happen-before-the-review) |
| GPW-85, GPW-86, GPW-89 Declined charge | Steven | #321, #322, #323, #333, #368 | Nobody has seen a declined card in QA. **Without that check, the proposal is not to accept them yet.** The e-mail works only in the local stack |
| GPW-80, GPW-90 Record of bids and payments | Steven | #324 | There are no penalties to record, because GPW-87 left the sprint |
| GPW-79, GPW-226 Request limits | Steven | #257. In QA, the 11th write in a minute answers `429` | The clearer messages (#355, #365, #372) are in QA since 2027-01-01, and nobody has checked them there |
| GPW-229 Idempotent publish | Steven | #258 | The repeated publish has not been tried in QA. The tests of CI cover it |

### First versions, only in the local stack

The Product Owner accepted this scope: they work with Docker Compose, and QA and PROD do not have them. Their code is in QA since #383, turned off.

| Item | Owner | Evidence |
|---|---|---|
| GPW-146 Keycloak for the staff | Joel | #276, #284, #289, #290, #294, #350, #361, #362 |
| GPW-148 Cache of the auctions | Julián | #307, #308 |
| GPW-149 Audit trail in MongoDB | Julián | #314, #315, #344, #349 |
| GPW-153 Search by meaning and assistant | Julián | #370 |
| GPW-154 E-mails with n8n | Julián | #338 to #342 |
| GPW-157 Notices over gRPC | Steven | #325, #331 |

### Documents, tests and delivery

| Item | Owner | Evidence |
|---|---|---|
| GPW-199 High availability design, GPW-225 Swagger, GPW-228 architecture tests | Steven | #183, #213, #207 |
| GPW-219 Endpoint workbook, GPW-220 full flow in Postman and Insomnia | Joel | The workbook in Jira. #185, #190, #208, #259, #360 |
| GPW-234 Mock server, GPW-235 process diagram | Julián | #242, #243, #227, #241 |
| GPW-236 Business rules with tests | Julián | #245, #309, #337, #366 |
| GPW-238, GPW-239, GPW-241 The project on the computer of each member | Joel, Julián, Steven | Screenshots in Jira |
| GPW-210 to GPW-213, GPW-224, GPW-243 Landing page with Astro | Everybody | Delivered on 2026-12-23 |

### From earlier sprints, and outside the product

- **Closed in this sprint or before:** GPW-60, GPW-62, GPW-72, GPW-81, GPW-82, GPW-95, GPW-97, GPW-130, GPW-131, GPW-133, GPW-170, GPW-171, GPW-176 and GPW-196.
- **Activities of the course:** GPW-188, GPW-194 and GPW-195 (cloud platforms), and GPW-214 to GPW-217 (React exercises).

## Open: one check is missing

Proposed result: **accepted if the check is done before the review.** If not, the item goes to the next sprint with only that check.

| Item | Owner | Evidence | What is missing |
|---|---|---|---|
| GPW-237 The buyer's card, API part | Julián | #264, #266, in QA | A card registered in QA, and a real charge on it in test mode |
| GPW-206 Screens of a declined payment | Jhon | #333 and #384, in QA | A declined card in QA |
| GPW-218 QA banner, GPW-231 live state, GPW-197 version on screen | Jhon | #268, #262, #374, #169, in QA. Checked in the Windows app, and in an emulator with #400 | The same check on a real Android phone |
| GPW-232 Mobile version | Jhon | #255, #263, #267, in QA | The check on a real phone. #400, in `dev`, corrects two faults that an emulator found: the back button closed the app, and the notice of a lost connection did not appear |
| GPW-155 Photo with WebAssembly | Jhon | #265, in QA | The measure on an Android phone |
| GPW-244 New logo | Jhon | #334, #335, #373, in QA | The icon on a real phone, and the installers |
| GPW-158 Result of an auction over SOAP | Julián | #371, in QA. On 2027-01-01, SOAP and REST gave the same result in the 24 auctions of QA | `APP_SOAP_ADDRESS` in QA. Without it, the WSDL has an address with `http`, and a client that uses it gets `401` |
| GPW-78 Lost connection | Jhon | #161, #209, #215, #279. The room came back in less than 4 seconds, six times out of six. In an emulator with #400, the notice appears and the bids stop | The same on a real phone that loses its signal |
| GPW-240 The project on the computer of Jhon | Jhon | Screenshots in Jira since 2026-12-24 | To move it to *Listo* |
| GPW-222 Site24x7 | Joel | #358. Four monitors since 2026-12-30 | The group with the four members, and the screenshot of the alert. Jira still says *Por hacer* |

## Open: not complete

Proposed result: **to the next sprint,** with the part that is missing.

| Item | Owner | What is ready | What is missing |
|---|---|---|---|
| GPW-66 Card form | Jhon | The form, #277, in QA | The second part: **the API accepts a bid from a user without a card** (BR-001) |
| GPW-156 Catalogue with GraphQL | Julián | #377, complete. Steven approved the spec and the API on 2027-01-01 | The answer of Jhon about "Mi cuenta", the merge, and then QA |
| GPW-93 Load and end-to-end tests | Julián | #343, and #399 with 1,000 items and 10,000 bids. The targets pass in CI | 50 people for 10 minutes in QA |
| GPW-69 Information pages | Joel | #282, #285, #288, #352. The pages are in the landing page | The server of the CMS, planned for the next sprint. The code that keeps its content in PostgreSQL is in `dev` (#385) |
| GPW-233 PageSpeed | Jhon | #236, #336. QA has 98 on mobile and 100 on desktop | The measure of PROD, after the release |
| GPW-221 Desktop installers | Joel | #188, #329 | To install and uninstall it on Windows, and write it down |
| GPW-223 Demo guide | Joel | #191, #269, #351, #379 | To use it in the rehearsal of GPW-209 |
| GPW-168 Security gate | Joel | #195. It passed in #330 | Its first run in `main` |

### They wait for AWS, or for a person outside the team

| Item | Owner | What is ready | What is missing |
|---|---|---|---|
| GPW-200 QA highly available | Joel | The scripts, in `dev` (#378 is the last one). #235, approved, waits for the release | The credit and the plan of the account (Jhon), the backups, and then the steps in order |
| GPW-201 PROD highly available | Joel | #381, the steps of PROD | See [decision 4](#decisions-of-the-product-owner): it leaves the sprint |
| GPW-150 Two instances | Steven | All the code: #297, #298, #318, #347 | To stop one instance in QA (GPW-200) |
| GPW-205 Apps behind the API Gateway | Jhon | #332 | The API Gateway of QA (GPW-200) |
| GPW-227 CQRS with a read database | Steven | All the code and its script: #260, #299, #300, #303, #306, #326, #353, #369 | The replica in QA (GPW-200) |
| GPW-91, GPW-127 Alarms by e-mail | Joel | #275, #281, #286, #287, #292, #320, #364 | To run the script in QA |
| GPW-151 Uptime checks and alerts | Joel | #328. Site24x7 works | The alarm of GPW-127 in QA, and then in PROD |
| GPW-92 Backups | Joel | #211, #283, #293 | To turn them on in QA and to restore one. **Today QA has no automatic backups** |
| GPW-202, GPW-230 Addresses | Joel, Jhon | #202, #228. QA is complete | The sign-in from the PROD domain still answers `403`. The script of PROD has to run at an agreed hour |
| GPW-121 HTTPS | Joel | #232, #357, #386, in QA | The same in PROD, and HTTPS between Cloudflare and our server (GPW-200) |
| GPW-147 Cloudflare | Joel | #248, #273, #327 | The load balancer (GPW-200), and the answers of the instructor to four questions |

### Built after the beta

The Product Owner approved these specs with the code after 2027-01-04. They are in the sprint in Jira, so they go to the next one.

| Item | Owner | Spec | Code |
|---|---|---|---|
| GPW-145 Microfrontend of the seller | Jhon | #346 | Not started |
| GPW-152 Text of an item from its photo | Steven | #305 | Five drafts of Joel, #390 to #394 |
| GPW-159 Catalogue with Next.js | Julián | #388. Steven reviews the task. One question for the instructor is open | Not started |
| GPW-160 React libraries | Jhon | #345, #356 | Five drafts of Joel, #389 and #395 to #398 |
| GPW-161 Dashboard of the administrator | Jhon | #354 | Not started |

## Work of the sprint itself

| Item | Owner | State |
|---|---|---|
| GPW-203 Events and records of the sprint | Joel | Open until the review |
| GPW-204 Tech Lead reviews and as-built documents | Steven | Up to date with what QA runs on 2027-01-01 (#348, #367, #402). Open until the review |
| GPW-207 Release checklist and pull request to `main` | Jhon | The record of QA has rows pending (#359, #375, #387). The pull request to `main` is not open |
| GPW-208 Backlog, specs and this review | Julián | Open until the review |
| GPW-209 Final presentation and demo | Julián | The presentation has the data of 2027-01-01 and waits for the approval of Jhon. The demo is rehearsed in the local stack, and the team decides where it runs |
| GPW-245 Workbook of the accounts of the project | Joel | *Por hacer*, for 2027-01-02 |

## Left over from Sprint 4

- **GPW-140 GitHub releases:** `v1.0.0` and `v1.1.0` are published. The link to the review in their notes is missing.
- **GPW-190 to GPW-193, cloud platforms practice:** the report was delivered on 2026-12-16. The record of the clean-up of each platform is missing. Heroku (GPW-190) never had a public QA or PROD, because it asks for a card, so its criteria are not met.

## Decisions of the Product Owner

1. **2026-12-24, GPW-231.** The last catalogue stays on screen without a connection, only to read. Nobody can bid without a connection, no personal data is stored, and the screen says that the data can be old.
2. **2026-12-27, scope.** GPW-67, GPW-68, GPW-87 and GPW-88 leave the sprint. MongoDB, n8n, the assistant, Keycloak and the microfrontend stay, as first versions (GPW-203).
3. **2026-12-27, order.** The declined charge goes first. Then MongoDB, n8n, the assistant, Keycloak and the microfrontend. What is not started on 2027-01-04 is shown as pending.
4. **2026-12-27, one instance in PROD.** If GPW-150 and GPW-205 are not in `dev` at the end of 2026-12-29, the beta goes to PROD with one instance, and GPW-201 leaves the sprint. **The condition was met:** #332 (GPW-205) and #347 (the last part of GPW-150) entered on 2026-12-30. The work for two instances in QA continues.
5. **2026-12-28, GPW-85, GPW-86 and GPW-89.** Spec approved with one change: the account shows every pending payment, not only one (#301).
6. **2026-12-28, GPW-80 and GPW-90.** Spec approved (#302). PostgreSQL has the record that counts, and MongoDB has a copy to read.
7. **2026-12-28, GPW-157.** Spec approved (#304). A notice in the log is enough for this sprint. The e-mails are only in GPW-154.
8. **2026-12-28, GPW-152.** Spec approved, to be built after the beta (#305).
9. **2026-12-28, GPW-206.** Spec of the declined payment screens approved (#278).
10. **2026-12-30, GPW-145, GPW-160 and GPW-161.** Specs approved, to be built after the beta (#346, #345, #354). If the course asks for one before, we decide again.
11. **2026-12-31, GPW-147 and GPW-151.** Specs approved (#327, #328). GPW-147 can close with the two criteria that depend on the instructor written as open.
12. **2027-01-01, GPW-159.** The public catalogue is built after the beta, beside the web app, and Steven Morales reviews it (#388).
13. **2027-01-01, Android.** The emulator is a check for every change of the app, and it does not close a task. GPW-78, GPW-155, GPW-197, GPW-218, GPW-231, GPW-232 and GPW-244 need a real phone. If nobody can do it before the review, they go to the next sprint with only that check (#400).

### Still open

| Question | Who answers | Where |
|---|---|---|
| Is a version of Next.js without Server Components enough for the course? | The instructor | GPW-159, #388 |
| Where does the demo run: in PROD, as the task asks, in QA or in the local stack? | The team | GPW-209 |
| On which day and at which hour do 50 people bid for ten minutes in QA? | The team | GPW-93, #343 |
| Does GPW-201 leave the sprint in Jira, as decision 4 says? | The Product Owner, with Joel | GPW-201 |

## Gaps that we have to say in the review

1. **A user without a card can bid.** BR-001 asks for a verified card. The API does not check it, and a winner without a card is charged on a test card of Stripe. It is the second part of GPW-66.
2. **PROD does not accept sign-ins from its own domain.** It answers `403` until its script runs.
3. **QA has no automatic backups.** If the server is lost, its data is lost.
4. **The photo of an item is not saved.** The form prepares it with WebAssembly and says that it is only a preview.
5. **The first versions do not work in QA or PROD.** Their code is in QA, turned off. Keycloak, the cache, MongoDB, n8n, gRPC and the assistant are shown on a computer.

## What has to happen before the review

In this order. Step 3 does not need the first two, so it can start before:

| # | Step | Who |
|---|---|---|
| 1 | Promote `dev` to QA again. It takes #400 (Android) and #401 (the number of the version), which are in `dev` since 2027-01-01. Without #401, PROD gets `1.1.1` | Joel |
| 2 | Set `APP_SOAP_ADDRESS` in QA, and repeat the full flow there | Joel |
| 3 | Set `STRIPE_PUBLISHABLE_KEY` in QA, and confirm that the webhook has the event `setup_intent.succeeded`. Register a test card, win an auction, and repeat with a card that is declined. It closes GPW-237 and GPW-206, and gives the evidence of GPW-85, GPW-86 and GPW-89 | Jhon. Julián sent him the key on 2027-01-01 |
| 4 | Install the APK of step 1 on an Android phone. The one of `1.1.1-qa.1060` does not install over `1.2.0-qa.891`. One session gives the evidence of GPW-78, GPW-155, GPW-197, GPW-218, GPW-231, GPW-232 and GPW-244 | Jhon, or a member with an Android phone |
| 5 | Turn on the backups of QA | Jhon |
| 6 | Complete the record of QA and open the pull request to `main`. The instructor approves it | Jhon |
| 7 | Rehearse the demo on Sunday 2027-01-03 | Everybody |

## Risks until 2027-01-04

| Risk | Effect | What reduces it |
|---|---|---|
| The instructor does not approve the pull request to `main` in time | The beta stays in QA, and PROD stays in `1.1.0` | Tell the instructor before, and open it as soon as QA passes. The review can show QA |
| High availability is not created before the review | Requirements 12, 13 and 17 are not met | Show the scripts and the plan as pending. Do not start the move of QA in the last day before the demo |
| The check of the card finds a mistake in the last days | The declined charge is not accepted | Do step 3 as soon as the key is in QA. It does not need the new promotion |
| QA has many new libraries since 2027-01-01 | A failure in the demo | Watch the memory of QA. The way back is written in #383 |
| The instructor asks for the first versions in QA or PROD | They are shown only on a computer | Say it before the demo, and have the local stack ready |

## Result of the review

*To be written on 2027-01-04, with the evidence of each item.*
