# GPW-147 — Cloudflare in front of QA and PROD

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Steven Morales and Jhon Avila |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-31 ([#327](https://github.com/jeyby99/subastas-en-vivo/pull/327)) |
| Jira | GPW-147 (US-38), epic GPW-144 |
| Requirements | Requirement 5 of the course; OWASP A02 and A04 (`docs/security/owasp.md`) |
| Depends on | [GPW-199](GPW-199-high-availability.md) and GPW-200 (load balancer and its certificate) |

## Context

The course asks for Cloudflare in front of the public addresses, so it filters attacks before they reach AWS. The story was written on 2026-12-05, before we had a domain. Since 2026-12-17 both environments have an address in `programacionwebuce.net`, a zone of the instructor. Much of the story already works, and part of it cannot be done as it was written, because the team cannot change that zone.

[`docs/security/cloudflare.md`](../security/cloudflare.md) has what we measured. This spec says what is missing, who does it and when the story can be closed.

## Domain model (DDD)

Not applicable: this task changes how the environments are reached, not the auction domain.

## Acceptance criteria

| Criterion of the story | State today | Criterion of this spec |
|---|---|---|
| DNS on Cloudflare, pointing to CloudFront | On Cloudflare, pointing to the fixed IPs | 1 |
| TLS *Full (strict)* | *Flexible* | 2 |
| WAF managed rules | Not confirmed | 4 |
| Rate-limit rule on `/api/auth/*` | In our API, not in Cloudflare | 5 |
| Documented in `infra/README.md` | Done in #248: it links to `docs/security/cloudflare.md` | 6 |

1. **Given** the domain of QA or PROD, **then** its name servers are Cloudflare's, it resolves to addresses of Cloudflare, and its answers have `Server: cloudflare` and `CF-RAY`.
2. **Given** a request that Cloudflare sends to AWS, **then** it goes over HTTPS to the load balancer, and Cloudflare verifies its certificate (*Full (strict)* for our two domains only).
3. **Given** a request from the internet straight to the load balancer, without Cloudflare, **then** it does not connect. The API Gateway and the CloudFront address of QA keep working.
4. **Given** the zone, **then** we have evidence from the instructor that the *Free Managed Ruleset* is on.
5. **Given** a host that repeats sign-ins or registrations, **then** it gets `429` before it can guess passwords: from our API, with the limits of GPW-120 and GPW-226, and with one address per visitor and not one per Cloudflare server.
6. **Given** `docs/security/cloudflare.md`, **then** each control says if it is on, how to check it and what is open.

## Contract

| Interface | Change |
|---|---|
| Addresses of QA and PROD, endpoints | No change |
| Zone of the instructor | A *Configuration Rule* with *Full (strict)* for `grupo2qa` and `grupo2prod`. He adds it with the other records of GPW-200 |
| Load balancer of each environment | Accepts only Cloudflare (443, and 80 for the visitors that write `http://`) and the VPC link of the API Gateway (443). CloudFront of QA enters by the gateway and by the domain (GPW-199), so it needs no rule |

## Decisions

- **The domains point to the load balancer, not to CloudFront.** The instructor asked for the address of each environment, and PROD has no CloudFront. Cloudflare already does the same job: HTTPS, cache and protection. Two networks in a row would add a hop and one more place to look at when something fails.
- **The sign-in limit stays in the API.** The free plan has one rate-limiting rule for the whole zone, which all the groups share. It counts only by IP, for 10 seconds, and blocks for 10 seconds. Our API blocks an e-mail after 5 failures and an address after 20, for 15 minutes, and we can test it.
- **A list of addresses and not a secret header.** A header that Cloudflare adds would need another rule in the zone, and its value would be known by whoever manages it. The ranges are public, and the repository already keeps them: `infra/nginx/update-real-ip-ranges.sh` updates them every month.

## Plan

1. **After GPW-200 has QA behind its load balancer:** the instructor adds the *Configuration Rule* in the same request as the records of the certificate, so he is asked once.
2. **Close the load balancer.** `infra/beanstalk/close-load-balancer.sh` creates its security group from the list of ranges in the repository. It is a step of its own, after the domain moves: before that, the trial needs the direct address. AWS allows 60 rules in a group, and it uses 31.
3. Check criteria 1 to 5 in QA, then in PROD, and update `docs/security/cloudflare.md`.

| Risk | How we reduce it |
|---|---|
| The instructor does not answer in time | Criteria 2 and 4 depend on him. The questions are written in `docs/security/cloudflare.md`; see answer 3 below |
| *Full (strict)* is turned on before the certificate exists | The site answers an error (`525` or `526`). The rule is added only after `https://` on the load balancer works |
| Cloudflare changes its ranges, and the load balancer rejects its new addresses | The monthly workflow opens a pull request; the script runs again after merging it |
| The limit that somebody set on `/api` (about 20 requests in 10 seconds) blocks a classroom | It is not ours. Question 4 to the instructor. For the demo, a phone with mobile data as a second network |

## Tasks

- [x] Measure what Cloudflare does today and document it (#248, #273)
- [x] The address of each visitor behind Cloudflare (#247)
- [ ] Send the four questions to the instructor
- [ ] *Full (strict)* in QA, then in PROD, with GPW-200 (1 h)
- [x] Script that closes the load balancer to other addresses, with its check in CI (3 h)
- [ ] Run it in QA, then in PROD, after the release checklist of GPW-200 (Jhon)
- [ ] Check in both environments and update the document (1 h)

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | The commands of *Check it again* in `docs/security/cloudflare.md` | Manual |
| 2 | `https://` on the load balancer with the domain as server name shows a valid certificate; screenshot of the rule from the instructor | Manual |
| 3 | `curl --connect-to` straight to the load balancer times out. The domain, the API Gateway and CloudFront answer `200` | Manual |
| 3 | The script against a pretend AWS, as in the other scripts of `infra/beanstalk` | CI |
| 4 | Screenshot or written answer of the instructor | Manual |
| 5 | `RequestLimitFilterTest` and the tests of `SignInLimitPerClient`; `scripts/check-client-address.sh` for the address | Unit, CI |
| 6 | Review of the document | Review |

## Out of scope

- An own domain for the team, and Cloudflare Access or Turnstile.
- Cloudflare Pages, where the landing page is: it is another account and has its own HTTPS.
- The load balancer and its certificate (GPW-200), and HSTS (GPW-121).

## Questions, answered by the Product Owner (2026-12-31)

1. The domains point to the load balancer and not to CloudFront. **Answer:** yes, for the reasons above.
2. The limit on `/api/auth/*` is in the API and not in Cloudflare. **Answer:** yes, it stays in our API.
3. If the instructor does not answer before 2027-01-04, do we close the story with criteria 2 and 4 open? **Answer:** yes, as long as both are written as open gaps in `docs/security/cloudflare.md` and in the record of the sprint. The rest does not depend on him.

## Sources

[Rate limiting rules by plan](https://developers.cloudflare.com/waf/rate-limiting-rules/), [managed rules](https://developers.cloudflare.com/waf/managed-rules/), [Full (strict)](https://developers.cloudflare.com/ssl/origin-configuration/ssl-modes/full-strict/), [CloudFront prefix list](https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/LocationsOfEdgeServers.html).
