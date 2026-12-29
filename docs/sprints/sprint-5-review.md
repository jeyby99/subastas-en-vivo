# Sprint 5 review: result of each item

Sprint *Sprint 5 - Beta release*, 2026-12-21 to 2027-01-04. Prepared by the Product Owner for GPW-208.

**Status of this document: draft, 2026-12-28 in the evening.** It shows what Jira and GitHub said at that moment. Nothing is accepted yet. The final results go in [Result of the review](#result-of-the-review), on 2027-01-04.

Rules, the same as in Sprint 4:

- An item is accepted only with evidence for every criterion. No criterion is reduced without a dated decision of the Product Owner.
- *Merged into `dev`* is not *checked in QA*. The tables say which one it is.
- The Product Owner owns some of these items. Another member accepts them.

On 2026-12-28, QA runs `1.2.0-qa.656` and PROD runs `1.1.0`.

## Sprint goal

> Live Auctions reaches its beta: QA and PROD run highly available behind an API Gateway and a load balancer on the instructor's domains, a declined charge follows its process, the remaining course requirements work in a first version, and the Astro landing page is delivered on 23/12.

| Part of the goal | State on 2026-12-28 |
|---|---|
| High availability, API Gateway and load balancer | **Not met yet.** The design is approved (#183) and the scripts are in `dev` (#246, #249 to #254, #256, #270). GPW-200 (QA) and GPW-201 (PROD) are *Por hacer* |
| A declined charge follows its process | **Not met yet.** The spec of the API is approved (#301), and the one of the screens is in review (#278). There is no code |
| The remaining course requirements | **In part.** See the next table |
| The landing page on 23/12 | **Delivered.** GPW-210 to GPW-213, GPW-224 and GPW-243 are *Listo* |

## Course requirements that were not complete

The numbers are the ones of the instructor's workbook. The others were complete on 2026-12-24.

| Requirement | State on 2026-12-28 | Where |
|---|---|---|
| 3 Roles | Buyer and seller work. The administrator has a first version in draft | GPW-146: #284, #289, #290, #294 |
| 4 Microfrontends | Not started | GPW-145 |
| 5 Keycloak | Spec approved, code in draft | GPW-146: #272, #276 |
| 7 Payments | Charges work in QA in test mode. The card of the buyer is in `dev`, and its form is in review | GPW-237: #264, #266. GPW-66: #277 |
| 11 Four databases, with a cache and a document one | The replica and the cache are in review. MongoDB and the vector database have a spec in review | GPW-227: #299, #300. GPW-148: #307, #308. GPW-149: #310. GPW-153: #312 |
| 12 API Gateway, 13 load balancer, 17 high availability | Scripts in `dev`. Nothing runs in QA or PROD | GPW-200, GPW-201 |
| 16 Monitoring and alerts | Sentry works. The alarms are in review or in draft, and Site24x7 has not started | GPW-127: #275. GPW-91: #281, #286, #287, #292. GPW-222 |
| 19 Language model, 21 RAG, 25 embeddings | Spec in review | GPW-153: #312 |
| 20 n8n | Spec in review | GPW-154: #311 |
| 24 WebAssembly | In `dev`, not in QA yet | GPW-155: #265 |
| 26 OWASP | In part. The record is `docs/security/owasp.md` | GPW-121, GPW-127, GPW-168 |

## Work that is already in `dev`

| Item | Owner | Evidence | What is missing |
|---|---|---|---|
| GPW-66 card of the buyer, API part (GPW-237) | Julián | #264, #266 | A real registration and charge with the test keys of Stripe in QA |
| GPW-236 Business rules with tests | Julián | #245 | The load test on QA. Its script is in #309 |
| GPW-234 Mock server, GPW-235 process diagram | Julián | #242, #243, #227, #241 | Nothing. They are *Listo* |
| GPW-218 QA banner | Jhon | #268 | The check in QA |
| GPW-231 Live state | Jhon | #262 | The check in QA |
| GPW-232 Mobile version | Jhon | #255, #263, #267 | The check in QA, on a phone |
| GPW-155 Photo with WebAssembly | Jhon | #265 | The check in QA |
| GPW-233 PageSpeed, GPW-230 addresses | Jhon | #236, #228 | The final measure, and the check of every address |
| GPW-78 Lost connection | Jhon | #161, #209, #215 | The merge of the measure in QA (#279) |
| GPW-92 Backups, GPW-127 sign-in alerts, GPW-168 security gate, GPW-121 HTTPS | Joel | #211, #197, #195, #232 | The definition of done of each one |
| GPW-202 Domains, GPW-221 desktop installers | Joel | #202, #188 | The definition of done of each one |
| GPW-220 Full flow in Postman and Insomnia, GPW-223 demo guide | Joel | #190, #208, #259, #191 | The merge of #269 for the guide |
| GPW-147 Cloudflare | Joel | #248 | The merge of #273 |
| GPW-199 High availability design, GPW-225 Swagger, GPW-228 architecture tests | Steven | #183, #213, #207 | Nothing. They are *Listo* |

## In review

| Item | Owner | Pull requests |
|---|---|---|
| GPW-226 Request limit | Steven | #257 |
| GPW-229 Idempotent publish | Steven | #258 |
| GPW-227 CQRS with a read database | Steven | #199, #260, #299, #300, #303, #306 |
| GPW-150 Live events with two instances | Steven | #297, #298, written by Joel |
| GPW-148 Cache of the auctions | Julián | #307, #308 |
| GPW-66 Card form, GPW-206 screens of a declined payment | Jhon | #277, #278 |
| GPW-85, GPW-86, GPW-89 Declined charge, GPW-80 and GPW-90 records, GPW-157 gRPC | Steven | Specs only: #301, #302, #304 |
| GPW-69 Information pages, GPW-91 alerts, GPW-146 Keycloak | Joel | #282, #285, #288; #280, #281, #286, #287, #292; #272, #276, #284, #289, #290, #294 |
| GPW-149, GPW-154, GPW-153 MongoDB, n8n and assistant | Julián | Specs only: #310, #311, #312 |

**These depend on each other.** #257, #258, #260, #299, #300, #306, #307 and #308 are merged in that order, and the promotion to QA (#274) goes before all of them.

## Without a pull request on 2026-12-28

GPW-93 (load and end-to-end tests), GPW-145 (microfrontend), GPW-151 (uptime checks), GPW-156 (GraphQL), GPW-158 (SOAP), GPW-159 (Next.js), GPW-160 (React libraries), GPW-161 (dashboard), GPW-201 (PROD highly available), GPW-205 (apps behind the API Gateway), GPW-207 (release checklist of the beta), GPW-209 (final presentation) and GPW-222 (Site24x7).

GPW-219 (endpoint workbook) delivers an Excel file, so its evidence is in Jira.

GPW-93 has related work in GPW-236. The Product Owner decides before the review which of them leave the sprint, with the team.

## Left over from Sprint 4

| Item | State on 2026-12-28 |
|---|---|
| GPW-60, GPW-62, GPW-72 | *Listo* in Jira |
| GPW-81, GPW-82 | Accepted in the [Sprint 4 review](sprint-4-review.md), but Jira still says *Por hacer*. The Product Owner has to update them |
| GPW-84 Automatic charge | Not accepted: AC4, the process of a declined charge, is GPW-85, GPW-86 and GPW-89 |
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

## Risks until 2027-01-04

| Risk | Effect | What reduces it |
|---|---|---|
| High availability is not created in AWS yet | The first part of the goal is not met | Start with QA. The review shows PROD as pending if QA is not stable |
| Many pull requests wait for each other | A late change in the first one delays all the others | Merge #274, and then the chain in its order |
| The declined charge has no code | The second part of the goal is not met | GPW-85, GPW-86 and GPW-89 go before the course requirements of the same owner |
| The first versions of MongoDB, n8n and the assistant run only on a computer | The instructor may ask for them in QA and PROD | Say it in the review, and show them in the local stack |

## Result of the review

*To be written on 2027-01-04, with the evidence of each item.*
