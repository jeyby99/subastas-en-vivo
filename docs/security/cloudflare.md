# Cloudflare in front of QA and PROD (GPW-147)

Requirement 5 of the course: Cloudflare in front of the public addresses, so it filters attacks before they reach AWS. Checked on 2026-12-25.

## What is in place

```
Browser ─HTTPS─> Cloudflare (zone programacionwebuce.net) ─HTTP 80─> fixed IP of QA or PROD: Nginx ─> API
```

The zone belongs to the instructor, who gave us both addresses on 2026-12-17. The team has no access to its panel and does not know its plan, so the table separates what we measured from what only he can see.

| Control | State | How we know |
|---|---|---|
| DNS of both domains in Cloudflare, with its proxy on | Done | The name servers are `jade` and `lakas.ns.cloudflare.com`, and both domains resolve to addresses of Cloudflare, not to ours |
| HTTPS with a valid certificate | Done up to Cloudflare | Certificate of Google Trust Services for `*.programacionwebuce.net`, until 2027-01-26; TLS 1.3 |
| HTTP visitors go to HTTPS, and HSTS | In `dev`, not yet in QA or PROD | GPW-121, in our Nginx |
| Encryption from Cloudflare to AWS (*Full (strict)*) | Pending | Mode *Flexible* today. GPW-200 adds the certificate on the load balancer |
| Protection against floods (DDoS) | Included in every Cloudflare plan | Not tested: an attack on a shared zone would affect the other groups |
| Managed rules of the firewall (WAF) | To confirm with the instructor | On the free plan, the *Free Managed Ruleset* is on by default |
| Limit on `/api/auth/*` in Cloudflare | Not used, see below | The free plan has one rule for the whole zone, shared by every group |

## Check it again

```bash
D=grupo2qa.programacionwebuce.net            # or grupo2prod.programacionwebuce.net
nslookup -type=NS programacionwebuce.net     # name servers of Cloudflare
curl -sI https://$D/health                   # "Server: cloudflare" and a CF-RAY header
curl -s https://$D/cdn-cgi/trace             # tls=TLSv1.3, and the Cloudflare city that answered (colo)
```

Answer of both domains on 2026-12-25: `200`, `Server: cloudflare`, `CF-RAY: …-MIA`.

## Where this differs from the task

- **The domains point to the fixed IPs, not to CloudFront.** The instructor's workbook asks for the address of each environment, and PROD has no CloudFront. The load balancer of GPW-200 replaces the fixed IPs.
- **The limit on sign-in is in our API, not in Cloudflare.** The API blocks an e-mail after 5 failures and an address after 20, for 15 minutes (GPW-120), and GPW-226 adds a limit of 10 requests a minute. The rule of the free plan counts for 10 seconds, and using it for our group would leave the others without one.

## What is still open

| Gap | Risk | Next step |
|---|---|---|
| The fixed IPs answer without Cloudflare | Who knows the IP skips its filters | With the load balancer of GPW-200, accept port 443 only from Cloudflare and from the API Gateway. Not possible before: QA on CloudFront also uses the fixed IP |
| Plain HTTP between Cloudflare and AWS | Passwords and tokens travel without encryption on that part | GPW-200 |
| Cloudflare accepts TLS 1.0 and 1.1 | Old versions with known weaknesses. A current browser uses 1.3 | Ask the instructor. The setting covers the whole zone, so it is his decision |
| The API saw the address of Cloudflare, not the visitor's | All the visitors of one Cloudflare server shared the sign-in limit | Fixed in #247 |

## Questions for the instructor

1. Is the *Free Managed Ruleset* on in the zone? A screenshot is enough as evidence.
2. Can the minimum TLS version be 1.2 for the zone?
3. When GPW-200 has its certificate: a Configuration Rule with *Full (strict)* only for our two domains.

## Sources

[WAF by plan](https://developers.cloudflare.com/waf/), [managed rules](https://developers.cloudflare.com/waf/managed-rules/), [rate limiting rules](https://developers.cloudflare.com/waf/rate-limiting-rules/), [minimum TLS version](https://developers.cloudflare.com/ssl/edge-certificates/additional-options/minimum-tls/), [addresses of Cloudflare](https://www.cloudflare.com/ips/).
