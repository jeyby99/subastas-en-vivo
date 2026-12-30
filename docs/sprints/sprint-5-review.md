# Sprint 5 review: result of each item

Sprint *Sprint 5 - Beta release*, 2026-12-21 to 2027-01-04. Prepared by the Product Owner for GPW-208.

**Status of this document: draft, 2026-12-30 at midday.** It shows what Jira and GitHub said at that moment, with the corrections of Joel and Jhon. Nothing is accepted yet. The final results go in [Result of the review](#result-of-the-review), on 2027-01-04.

Rules, the same as in Sprint 4:

- An item is accepted only with evidence for every criterion. No criterion is reduced without a dated decision of the Product Owner.
- *Merged into `dev`* is not *checked in QA*. The tables say which one it is.
- The Product Owner owns some of these items. Another member accepts them.

On 2026-12-30, QA runs `1.2.0-qa.750` (#274, merged on 2026-12-28 at night) and PROD runs `1.1.0`. What entered `dev` later waits for the next promotion to QA (#330).

## Sprint goal

> Live Auctions reaches its beta: QA and PROD run highly available behind an API Gateway and a load balancer on the instructor's domains, a declined charge follows its process, the remaining course requirements work in a first version, and the Astro landing page is delivered on 23/12.

| Part of the goal | State on 2026-12-30 |
|---|---|
| High availability, API Gateway and load balancer | **Not met yet.** The design is approved (#183) and the scripts are in `dev` (#246, #249 to #254, #256, #270, #291). #235 is approved and waits for its script to run in AWS. GPW-200 (QA) and GPW-201 (PROD) are *Por hacer* |
| A declined charge follows its process | **In code, not in QA.** The API part is in `dev` since 2026-12-30 (#321 to #324). Its screens are in review (#333). Both go to QA together with #330 |
| The remaining course requirements | **In part.** See the next table |
| The landing page on 23/12 | **Delivered.** GPW-210 to GPW-213, GPW-224 and GPW-243 are *Listo* |

## Course requirements that were not complete

The numbers are the ones of the instructor's workbook. The others were complete on 2026-12-24.

| Requirement | State on 2026-12-30 | Where |
|---|---|---|
| 3 Roles | Buyer and seller work. The administrator has a first version in `dev`: one read-only route, which runs only in the local stack | GPW-146: #284, #289, #290 |
| 4 Microfrontends | No code. The spec is in review | GPW-145: #346 |
| 5 Keycloak | In `dev`, only in the local stack. The check with a real sign-in is approved | GPW-146: #272, #276, #294 |
| 7 Payments | Charges work in QA in test mode. The API of the buyer's card is in QA, and its form is in `dev` | GPW-237: #264, #266. GPW-66: #277 |
| 11 Four databases, with a cache and a document one | The read replica is in `dev`. The cache and MongoDB have their code approved, not merged. The vector database has its spec approved | GPW-227: #299, #300, #326. GPW-148: #307, #308. GPW-149: #314, #315, #344. GPW-153: #312 |
| 12 API Gateway, 13 load balancer, 17 high availability | Scripts in `dev`. Nothing runs in QA or PROD | GPW-200, GPW-201 |
| 16 Monitoring and alerts | Sentry works. The alarms are in `dev`, and nobody has turned them on in AWS yet. The spec of the uptime checks is approved. Site24x7 has not started | GPW-127: #275. GPW-91: #281, #286, #287, #292, #320. GPW-151: #328. GPW-222 |
| 19 Language model, 21 RAG, 25 embeddings | Spec approved, no code | GPW-153: #312 |
| 20 n8n | Spec in `dev`. The code is complete in five pull requests: three approved and two in review | GPW-154: #311, #338 to #342 |
| 24 WebAssembly | In QA. The check is missing | GPW-155: #265 |
| 26 OWASP | In part. The record is `docs/security/owasp.md` | GPW-121, GPW-127, GPW-168 |

## In QA

| Item | Owner | Evidence | What is missing |
|---|---|---|---|
| GPW-237 The buyer's card, API part | Julián | #264, #266 | A real registration and a real charge with the test keys of Stripe in QA. They need the form of GPW-66 there |
| GPW-218 QA banner | Jhon | #268, checked in the Windows app, with screenshots in Jira | The check on an Android phone |
| GPW-231 Live state | Jhon | #262, checked in the Windows app, with screenshots in Jira | The check on an Android phone |
| GPW-232 Mobile version | Jhon | #255, #263, #267 | The check on a phone |
| GPW-155 Photo with WebAssembly | Jhon | #265 | The check in QA |
| GPW-233 PageSpeed | Jhon | #236. Measured again in QA: 98 on mobile and 100 on desktop | The merge of the results (#336), and the measure of PROD after the release |

## In `dev`, not in QA yet

| Item | Owner | Evidence | What is missing |
|---|---|---|---|
| GPW-66 Card form | Jhon | #277 | The check in QA, with the test keys of Stripe |
| GPW-85, GPW-86 and GPW-89 Declined charge | Steven | #321, #322, #323 | The screens (#333) and the check in QA |
| GPW-80 and GPW-90 Record of bids and payments | Steven | #324 | They are *Listo* in Jira. The check in QA and the acceptance of the Product Owner |
| GPW-79 and GPW-226 Request limits | Steven | #257 | The same |
| GPW-229 Idempotent publish | Steven | #258 | The same |
| GPW-227 CQRS with a read database | Steven | #199, #260, #299, #300, #303, #306, #326 | The replica in QA depends on GPW-200 |
| GPW-150 Live events with two instances | Steven | #297, #298, #318, written by Joel | The limits shared by the instances (#347), and two instances in QA (GPW-200) |
| GPW-157 Notification service over gRPC | Steven | #304, #325 | The call from the API (#331) |
| GPW-146 Keycloak | Joel | #272, #276, #284, #289, #290 | The merge of #294 |
| GPW-91 and GPW-127 Alerts | Joel | #275, #281, #286, #287, #292, #320 | To turn on the alarms in AWS |
| GPW-69 Information pages | Joel | #282, #285 | The merge of #288 |

## Other merged items

Their code is in QA, or they are not part of the application.

| Item | Owner | Evidence | What is missing |
|---|---|---|---|
| GPW-234 Mock server, GPW-235 process diagram | Julián | #242, #243, #227, #241 | Nothing. They are *Listo* |
| GPW-199 High availability design, GPW-225 Swagger, GPW-228 architecture tests | Steven | #183, #213, #207 | Nothing. They are *Listo* |
| GPW-236 Business rules with tests | Julián | #245, #309. The load test ran on QA on 2026-12-29 | The merge of its result (#337) |
| GPW-78 Lost connection | Jhon | #161, #209, #215. The time to recover the room in QA is in #279 | The acceptance of the Product Owner |
| GPW-92 Backups | Joel | #211, #283 | The merge of #293 |
| GPW-230 Addresses | Jhon | #228 | The sign-in from the PROD domain still answers `403`. The script of PROD has to run at an hour agreed with the team |
| GPW-121 HTTPS, GPW-168 security gate, GPW-202 domains | Joel | #232, #195, #202 | The definition of done of each one. #162 (HTTPS in PROD) has conflicts with `dev` |
| GPW-221 Desktop installers | Joel | #188 | The merge of #329 |
| GPW-220 Full flow in Postman and Insomnia, GPW-223 demo guide | Joel | #190, #208, #259, #191, #269 | The definition of done of each one |
| GPW-147 Cloudflare | Joel | #248, #273 | The merge of its spec (#327), and Cloudflare in front of the domains |

## In review

| Item | Owner | Pull requests | State |
|---|---|---|---|
| GPW-206 Screens of a declined payment | Jhon | #333 | Approved by Steven. It waits for the Product Owner |
| GPW-205 Apps behind the API Gateway | Jhon | #332 | Approved |
| GPW-244 New logo | Jhon | #334, #335 | In review |
| GPW-148 Cache of the auctions | Julián | #307, #308 | Approved |
| GPW-149 MongoDB | Julián | #314, #315, #344 | Approved. The rejected bids go in one more pull request |
| GPW-154 n8n | Julián | #338 to #342 | #338, #341 and #342 approved. #339 and #340 in review |
| GPW-93 Load test | Julián | #343 | Approved. The run on QA needs a date agreed with the team |
| GPW-204 As-built documents | Steven | #348 | In review |

Only a spec: GPW-153 (#312), GPW-145 (#346), GPW-160 (#345) and GPW-151 (#328). GPW-152 has its spec in `dev` (#305) and is built after the beta.

**Some of these depend on each other:**

- #333 goes into `dev` before the promotion to QA (#330).
- #307 goes before #308, #314, #315 and #344, and also before #347.
- #338 goes before #341, #342 and #331. #339 goes before #340.

## Without a pull request on 2026-12-30

GPW-156 (GraphQL), GPW-158 (SOAP), GPW-159 (Next.js), GPW-161 (dashboard), GPW-201 (PROD highly available), GPW-207 (release checklist of the beta), GPW-209 (final presentation) and GPW-222 (Site24x7).

GPW-219 (endpoint workbook) delivers an Excel file, so its evidence is in Jira.

The Product Owner decides before the review which of them leave the sprint, with the team.

## Left over from Sprint 4

| Item | State on 2026-12-30 |
|---|---|
| GPW-60, GPW-62, GPW-72, GPW-81, GPW-82 | *Listo* in Jira |
| GPW-84 Automatic charge | Not accepted yet: AC4, the process of a declined charge, is GPW-85, GPW-86 and GPW-89. Its code is in `dev`, and the check in QA is missing |
| GPW-140 GitHub releases | Waits for the release of the beta |
| GPW-197 Version on screen | The check on Android is missing |

## Decisions of the Product Owner

1. **2026-12-24, GPW-231.** The last catalogue stays on screen without a connection, only to read. Nobody can bid without a connection, no personal data is stored, and the screen says that the data can be old.
2. **2026-12-27, GPW-146.** Keycloak comes back into the sprint as a first version: it runs in Docker Compose, with one read-only route for the administrator (GPW-203).
3. **2026-12-27, GPW-149, GPW-153 and GPW-154.** MongoDB, the assistant and n8n stay in the sprint as first versions. The order is: cache, MongoDB, n8n and assistant.
4. **2026-12-28, GPW-85, GPW-86 and GPW-89.** Spec approved with one change: the account shows every pending payment, not only one (#301). Steven builds them.
5. **2026-12-28, GPW-80 and GPW-90.** Spec approved (#302). PostgreSQL has the record that counts, and MongoDB has a copy to read.
6. **2026-12-28, GPW-157.** Spec approved (#304). A notice in the log is enough for this sprint. The e-mails are only in GPW-154.
7. **2026-12-28, GPW-152.** Spec approved, to be built after the beta (#305).
8. **2026-12-28, GPW-206.** Spec of the declined payment screens approved (#278).

### Still open

| Question | Where |
|---|---|
| Is the microfrontend built in this sprint, and with which criteria? | GPW-145, #346 |
| Is the comparison of React libraries built in this sprint? | GPW-160, #345 |
| On which day and at which hour do 50 people bid for ten minutes in QA? | GPW-93, #343 |

## Risks until 2027-01-04

| Risk | Effect | What reduces it |
|---|---|---|
| High availability is not created in AWS yet | The first part of the goal is not met | Start with QA. The review shows PROD as pending if QA is not stable |
| Many approved pull requests are not merged | They have conflicts with each other, and a late change delays all the others | Merge them in the order of [In review](#in-review) |
| The declined charge reaches QA in the last days | There is little time to correct what the check finds | Merge #333, then #330, and check the complete flow in QA the same day |
| The first versions of Keycloak, MongoDB, n8n and the notification service run only on a computer | The instructor may ask for them in QA and PROD | Say it in the review, and show them in the local stack |
| Four stories have no code or spec yet: GPW-156, GPW-158, GPW-159 and GPW-161 | Their course requirements are not shown | The Product Owner decides with the team which ones leave the sprint |

## Result of the review

*To be written on 2027-01-04, with the evidence of each item.*
