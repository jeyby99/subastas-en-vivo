# PageSpeed of the web app, 2026-12-24

GPW-233: measure the web app, fix what lowers the score and measure again. Tool: [PageSpeed Insights](https://pagespeed.web.dev), Lighthouse 13.9.0.

## The course domain cannot be measured yet

PageSpeed Insights gets `403` from `grupo2qa.programacionwebuce.net`, so [its result](https://pagespeed.web.dev/analysis/https-grupo2qa-programacionwebuce-net/tgyxo1wgloewlj5n4tq3ey?form_factor=mobile) (Performance 100, SEO 40) describes an error page, not our app. **Do not use it as evidence.** A normal browser gets `200`. The domain is behind Cloudflare, whose zone belongs to the instructor.

The figures below are from the CloudFront address of QA, which serves the same build.

## First result

[Report](https://pagespeed.web.dev/analysis/https-d3c4b42o70et93-cloudfront-net/0zlzoxov1pu9oj0od4bnml?form_factor=mobile) of the catalogue, version of 2026-12-24:

| Device | Performance | Accessibility | Best practices | SEO | LCP | CLS | TBT |
|---|---|---|---|---|---|---|---|
| Mobile | 89 | 100 | 100 | 100 | 3.0 s | 0.129 | 0 ms |
| Desktop | 75 | 100 | 100 | 100 | 0.7 s | 0.938 | 0 ms |

## Causes and changes

| Cause | Change |
|---|---|
| While the auctions load, the page is short and the footer is on screen. When they arrive, the footer jumps 1,570 px down and the new scroll bar moves the rest 7 px | The loading message keeps the height of the screen, so the footer starts below it. Also in the auction room and after publishing |
| The page waits for the style sheet of Google Fonts (about 750 ms on mobile) | The font is part of the build. The security policy no longer allows the Google Fonts addresses |

## Comparison on one computer

Lighthouse 13.9.1, the build before and after the change, with the same 20 auctions of QA and the same server. The scores are lower than in PageSpeed Insights on mobile because the computer was busy (TBT above 1 s in both), so compare the columns, not the score with the first table.

| Device | Build | Performance | FCP | LCP | CLS |
|---|---|---|---|---|---|
| Mobile | Before | 67 | 1.6 s | 2.9 s | 0.129 |
| Mobile | After | 76 | 0.8 s | 2.3 s | 0 |
| Desktop | Before | 75 | 0.6 s | 0.9 s | 0.938 |
| Desktop | After | 91 | 0.2 s | 0.5 s | 0 |

## Pending

- Measure QA again in PageSpeed Insights when this version is deployed.
- Measure an auction room, and PROD.
- Measure the course domains, if the instructor lets PageSpeed Insights through Cloudflare.
- Unused JavaScript: 65 KiB in the main file.
- Measure again after the mobile redesign (GPW-232) and the photo compression (GPW-155).
