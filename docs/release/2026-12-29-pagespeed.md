# PageSpeed of the web app, 2026-12-29

GPW-233: second measurement, with the changes of [2026-12-24](2026-12-24-pagespeed.md), the mobile redesign (GPW-232) and the photo compression (GPW-155) in QA. Tool: [PageSpeed Insights](https://pagespeed.web.dev), Lighthouse 13.9.0, one run for each row.

## QA, version 1.2.0-qa.750

CloudFront address, which serves the same build as the course domain.

| Page | Device | Performance | Accessibility | Best practices | SEO | LCP | CLS | TBT |
|---|---|---|---|---|---|---|---|---|
| [Catalogue](https://pagespeed.web.dev/analysis/https-d3c4b42o70et93-cloudfront-net/tvpy6btucjjliqhmz9kwxw?form_factor=mobile) | Mobile | 98 | 100 | 100 | 100 | 2.3 s | 0.058 | 0 ms |
| Catalogue | Desktop | 100 | 100 | 100 | 100 | 0.6 s | 0.051 | 0 ms |
| [Auction room](https://pagespeed.web.dev/analysis/https-d3c4b42o70et93-cloudfront-net-subastas-31e402de-a969-4551-9842-a347ed75720e/3r41l0bpwb55yjnpliv2el?form_factor=mobile) (closed auction) | Mobile | 97 | 100 | 100 | 100 | 2.6 s | 0 | 0 ms |
| Auction room (closed auction) | Desktop | 100 | 100 | 100 | 100 | 0.6 s | 0 | 0 ms |

Every category is above 90. Before the changes, the catalogue had 89 on mobile and 75 on desktop, with a CLS of 0.129 and 0.938.

## PROD, version 1.1.0

PROD does not have these changes yet. It has no CloudFront address, so this is its fixed IP, over HTTP.

| Page | Device | Performance | Accessibility | Best practices | SEO | LCP | CLS | TBT |
|---|---|---|---|---|---|---|---|---|
| [Catalogue](https://pagespeed.web.dev/analysis/http-32-198-246-37/r7q2c6rupg0bjpt99xgjmb?form_factor=mobile) | Mobile | 87 | 100 | 78 | 91 | 4.1 s | 0 | 0 ms |
| Catalogue | Desktop | 99 | 100 | 78 | 91 | 0.9 s | 0 | 0 ms |

This is the "before" of PROD. Measure it again after the release of 1.2.0.

## The rest of the layout shift

PageSpeed opens `/`, which redirects to the auctions. For an instant that page was empty, with the footer on screen, and the footer jumped when the auctions arrived. The page now keeps the height of the screen while it redirects.

CLS on one computer, with the same auctions of QA and the answers of the server delayed (two runs, highest value):

| Page | Device | Before | After |
|---|---|---|---|
| `/` | Mobile | 0.062 | 0.002 |
| `/` | Desktop | 0.021 | 0.001 |

The browser test of the layout shift did not open `/`. Now it does, and it fails with the code before the change.

## Pending

- Measure PROD after the release of 1.2.0.
- The course domains: PageSpeed Insights still gets `403` from Cloudflare on `grupo2qa.programacionwebuce.net` ([report](https://pagespeed.web.dev/analysis/https-grupo2qa-programacionwebuce-net/f2dxf9m4k2skudgvv92pbm?form_factor=mobile), not valid as evidence). Only the instructor can allow it.
- An open auction: QA had none on this date.
- Unused JavaScript: 65 KiB in the main file. The score is above 90 without this change.
