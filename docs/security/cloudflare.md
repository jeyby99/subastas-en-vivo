# Cloudflare in front of QA and PROD (GPW-147)

Requirement 5 of the course: Cloudflare in front of the public addresses, so it filters attacks before they reach AWS. Checked on 2026-12-25 and again on 2026-12-27, after the QA release `1.2.0-qa.656`.

## What is in place

```
Browser ─HTTPS─> Cloudflare (zone programacionwebuce.net) ─HTTP 80─> fixed IP of QA or PROD: Nginx ─> API
```

The zone belongs to the instructor, who gave us both addresses on 2026-12-17. The team has no access to its panel and does not know its plan, so the table separates what we measured from what only he can see.

| Control | State | How we know |
|---|---|---|
| DNS of both domains in Cloudflare, with its proxy on | Done | The name servers are `jade` and `lakas.ns.cloudflare.com`, and both domains resolve to addresses of Cloudflare, not to ours |
| HTTPS with a valid certificate | Done up to Cloudflare | Certificate of Google Trust Services for `programacionwebuce.net`, until 2027-02-24; TLS 1.3 |
| HTTP visitors go to HTTPS, and HSTS | Done in QA. PROD waits for its next release | GPW-121, in our Nginx. `http://` answers `301` in QA and still `200` in PROD |
| Encryption from Cloudflare to AWS (*Full (strict)*) | Pending | Mode *Flexible* today. GPW-200 adds the certificate on the load balancer |
| Protection against floods (DDoS) | Included in every Cloudflare plan | Not tested: an attack on a shared zone would affect the other groups |
| Managed rules of the firewall (WAF) | To confirm with the instructor | On the free plan, the *Free Managed Ruleset* is on by default |
| Limit of requests to `/api` | **Active in QA, not set by us** | Cloudflare answers `429` after about 20 requests in less than 10 seconds from one address, see below |

## Check it again

```bash
D=grupo2qa.programacionwebuce.net            # or grupo2prod.programacionwebuce.net
nslookup -type=NS programacionwebuce.net     # name servers of Cloudflare
curl -sI https://$D/health                   # "Server: cloudflare" and a CF-RAY header
curl -s https://$D/cdn-cgi/trace             # tls=TLSv1.3, and the Cloudflare city that answered (colo)
```

Answer of both domains on 2026-12-25: `200`, `Server: cloudflare`, `CF-RAY: …-MIA`.

## The limit of Cloudflare on `/api`

Found on 2026-12-27, when a run of the full flow against QA failed. The `429` comes from Cloudflare and not from our API: it has `Retry-After: 10` and no `X-Instance` header, which our Nginx adds to every answer.

| Test from one address | Result |
|---|---|
| `GET /api/auctions` without a pause | `429` on request 21, after 2.8 seconds |
| `GET /api/auctions`, one a second | 15 of 15 answered `200` |
| `GET /health` without a pause | 25 of 25 answered `200` |

The exact number and the date of the rule are unknown: only the instructor sees them. PROD was not measured.

**Why it matters:** a classroom shares one public address, and opening an auction makes 4 requests to `/api`. About 5 people who open one at the same moment reach the limit, and some of them see an error.

**Until it changes:** run the collections against QA with a pause. `newman run … --delay-request 2000` passed 35 of 35 checks.

## Where this differs from the task

- **The domains point to the fixed IPs, not to CloudFront.** The instructor's workbook asks for the address of each environment, and PROD has no CloudFront. The load balancer of GPW-200 replaces the fixed IPs.
- **The limit on sign-in is in our API, not in Cloudflare.** The API blocks an e-mail after 5 failures and an address after 20, for 15 minutes (GPW-120), and GPW-226 adds a limit of 10 requests a minute. A rule of the free plan counts for 10 seconds only, and it covers the whole zone.

## What is still open

| Gap | Risk | Next step |
|---|---|---|
| The fixed IPs answer without Cloudflare | Who knows the IP skips its filters | With the load balancer of GPW-200, [`close-load-balancer.sh`](../../infra/beanstalk/README.md#close-the-load-balancer-gpw-147) accepts only Cloudflare and the API Gateway. Not possible before: QA on CloudFront also uses the fixed IP |
| Plain HTTP between Cloudflare and AWS | Passwords and tokens travel without encryption on that part | GPW-200 |
| No evidence that the managed rules (WAF) are on | We cannot say that Cloudflare filters known attacks | Question 1 to the instructor |
| Cloudflare accepts TLS 1.0 and 1.1 | Old versions with known weaknesses. A current browser uses 1.3 | Ask the instructor. The setting covers the whole zone, so it is his decision |
| Cloudflare limits `/api` by address | A demo in a classroom can be blocked | Ask the instructor to raise the limit (question 4) |
| Cloudflare blocks visitors from other countries | It answers `403` to the monitors that we tried outside Ecuador, and probably to Stripe (see below) | Ask the instructor for an exception for `/api/webhooks/stripe` (question 5), only if PROD gets payments |
| The API saw the address of Cloudflare, not the visitor's | All the visitors of one Cloudflare server shared the sign-in limit | Fixed in #247, in QA since 2026-12-27 |

## Payments in PROD need a way in for Stripe

Found on 2027-01-01. A server of GitHub asked for `GET /api/auctions` and got `403` from `grupo2qa` and `grupo2prod`, and `200` from the CloudFront address of QA ([run](https://github.com/jeyby99/subastas-en-vivo/actions/runs/53237348036)). From Ecuador, both domains answer `200`. It looks like a country rule of the zone.

Stripe verifies each card with a webhook. In QA the webhook uses the CloudFront address, so it arrives. PROD has no CloudFront, so Cloudflare would probably block it, and no card would be verified. This was **not tested with Stripe**. Before payments are turned on in PROD, one of these is needed: the exception of question 5, or a CloudFront address for PROD.

## Questions for the instructor

1. Is the *Free Managed Ruleset* on in the zone? A screenshot is enough as evidence.
2. Can the minimum TLS version be 1.2 for the zone?
3. When GPW-200 has its certificate: a Configuration Rule with *Full (strict)* only for our two domains.
4. Which rate limiting rule is on in the zone, and can its limit be higher? A demo needs about 4 requests for each person who opens an auction.
5. Is there a rule that blocks other countries? If PROD gets payments, can `/api/webhooks/stripe` of `grupo2prod` be an exception? The API checks the signature of each message.

## Sources

[WAF by plan](https://developers.cloudflare.com/waf/), [managed rules](https://developers.cloudflare.com/waf/managed-rules/), [rate limiting rules](https://developers.cloudflare.com/waf/rate-limiting-rules/), [minimum TLS version](https://developers.cloudflare.com/ssl/edge-certificates/additional-options/minimum-tls/), [addresses of Cloudflare](https://www.cloudflare.com/ips/).
