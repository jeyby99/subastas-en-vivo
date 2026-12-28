# GPW-155 — Resize and compress the photo of an item in the browser with WebAssembly

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Ávila |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-24 (#240), as a technical module only |
| Jira | GPW-155 (US-46) |
| Requirements | Course requirement 24 (WebAssembly); required for the beta since 2026-12-22 |

## Context

The publish form already makes the photo smaller, with the canvas of the browser (`lib/image.ts`): 900 px on the long side, JPEG at 75 %. The course requires WebAssembly.

**The photo is not saved today.** With the real API, `httpApi.ts` sends only an image that already has a web address, and the API accepts an address of at most 500 characters. The seller chooses a photo, sees it in the preview, and the auction is published without it. Compressing it better changes nothing for the buyer until the API can receive it.

This task covers requirement 24 with the module, the measurements and the phone test. It does not mean that sellers can publish photos, and the review and the demo must say so.

## Domain model (DDD)

- **Bounded context:** Catalog.
- **Invariants this task must protect:** the photo stays optional; if it cannot be processed, the seller can publish without it.
- **Domain events:** none.

## Acceptance criteria

1. **Given** a JPEG or PNG from a phone, **when** the seller chooses it, **then** a WebAssembly module resizes it to 1,200 px at most on the long side and compresses it, without blocking the screen.
2. **Given** a photo smaller than that, **then** it is not enlarged, and the result is never heavier than the original.
3. **Given** a photo taken with the phone turned, **then** it keeps its correct position.
4. **Given** a file that is not an image or cannot be read, **then** the form says so and the rest of the data stays.
5. **Given** the same three photos on a computer and on an Android phone, **then** the size and the time are measured, for the canvas of today and for WebAssembly, and written down.
6. **Given** someone who does not publish, **then** the module is not downloaded.
7. **Given** the Content-Security-Policy, **then** it allows WebAssembly and still blocks `eval` and scripts of other sites.
8. **Given** the API cannot save photos yet, **when** the seller chooses one, **then** the form says that it is a preview and that buyers will not see it.

## Contract

| Interface | Change |
|---|---|
| `shrinkPhoto(file)` | Same use, new implementation |
| Content-Security-Policy | `script-src` adds `'wasm-unsafe-eval'` in its three copies: Nginx, `csp.ts` and CloudFront |
| REST API | None in this spec; see the first open question |

## Plan

- `@jsquash/jpeg`, `@jsquash/png` and `@jsquash/resize` (Apache 2.0), compiled to WebAssembly. They run in a Web Worker loaded only in the publish form.
- The files are served by our own build, so `connect-src` and `worker-src` stay as they are.
- The JPEG is decoded with `preserveOrientation: true`. The default ignores the EXIF orientation, and criterion 3 would fail with most phone photos.
- The result is always a JPEG, which has no transparency, so a transparent PNG gets a white background.
- If WebAssembly is not available, the canvas of today does the work. The result says which path was used, so the canvas is never measured or shown as WebAssembly.
- The Windows app loads its files from `app://`: the module and the worker are checked there too.
- The policy of CloudFront is a change in AWS: Joel applies it with the normal process, first in QA.
- **Risks:** the CSP is less strict, although it allows only WebAssembly and not text turned into code; `owasp.md` and ADR-0004 are updated. A photo of 12 megapixels uses about 48 MB once it is open, so it is tested on a modest phone.

## Tasks

- [x] Decision of the first open question
- [x] Worker with the codecs, and its tests
- [x] Notice of the preview in the form and in the "Photo ready" frame of GPW-232
- [x] CSP in the three places, with the test that compares them (Joel still has to apply the CloudFront one in AWS)
- [ ] Measurements in `docs/release/`: the computer is done, the Android phone is missing

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 3, 4 | Photos of the test folder: large, small, turned, transparent PNG and broken | Unit and E2E |
| 5 | Table with size, time and path used (WebAssembly or canvas) | Manual |
| 6, 7 | Requests of the catalogue and the publish form; CSP errors in the console | E2E |
| 7 | The publish form in the Windows app | Manual |
| 8 | Text of the form with a photo chosen | Unit |

## Out of scope

- Saving the photo: a separate task (see the decisions).
- More than one photo per item.
- HEIC photos.

## Decisions of the Product Owner, 2026-12-24

1. **Where the photo is saved:** in a separate task, in a private S3 bucket and through the API, because two instances cannot share a local folder (GPW-199). It is a proposal in GPW-155, not yet in the sprint nor assigned. Until it is done, the beta shows the module and its measurements, but the buyer still sees no photo.
2. **Who reviews:** Joel, because the risk is in the CSP, in CloudFront and in the three builds. If he has no time, Steven.
