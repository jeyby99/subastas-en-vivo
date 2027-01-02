# Photo of an item: canvas and WebAssembly, 2026-12-27

GPW-155, criterion 5: the same three photos in both ways, on a computer (2026-12-27) and on an Android phone (2027-01-01). The photo is still a preview: the API does not save it.

## Computer

Windows 11, 16 GB of memory, Edge 159 without a window, development server. Median of five times. "Longest block" is how long the page could not answer.

| Photo | Way | Result (px) | Before (KB) | After (KB) | Time (ms) | Longest block (ms) |
|---|---|---|---|---|---|---|
| Landscape, 12 MP, JPEG | Canvas, 900 px (before this task) | 900 x 675 | 1,145 | 34 | 113 | 51 |
| | Canvas, 1,200 px | 1200 x 900 | 1,145 | 55 | 130 | 69 |
| | **WebAssembly, 1,200 px** | 1200 x 900 | 1,145 | **42** | 1,202 | **6** |
| Turned phone, 12 MP, JPEG | Canvas, 900 px (before this task) | 675 x 900 | 1,423 | 70 | 122 | 62 |
| | Canvas, 1,200 px | 900 x 1200 | 1,423 | 112 | 161 | 93 |
| | **WebAssembly, 1,200 px** | 900 x 1200 | 1,423 | **91** | 1,395 | **7** |
| Screenshot, 1080 x 2400, PNG | Canvas, 900 px (before this task) | 405 x 900 | 1,061 | 32 | 55 | 26 |
| | Canvas, 1,200 px | 540 x 1200 | 1,061 | 50 | 55 | 29 |
| | **WebAssembly, 1,200 px** | 540 x 1200 | 1,061 | **40** | 689 | **6** |

## Android phone

Xiaomi 24117RN76L, Android 16, Chrome 140, development server on the computer through a USB cable, battery at 34 %. Median of five times.

| Photo | Way | Result (px) | Before (KB) | After (KB) | Time (ms) | Longest block (ms) |
|---|---|---|---|---|---|---|
| Landscape, 12 MP, JPEG | Canvas, 900 px (before this task) | 900 x 675 | 1,145 | 33 | 217 | 110 |
| | Canvas, 1,200 px | 1200 x 900 | 1,145 | 55 | 269 | 157 |
| | **WebAssembly, 1,200 px** | 1200 x 900 | 1,145 | **42** | 2,168 | **31** |
| Turned phone, 12 MP, JPEG | Canvas, 900 px (before this task) | 675 x 900 | 1,423 | 70 | 261 | 136 |
| | Canvas, 1,200 px | 900 x 1200 | 1,423 | 112 | 314 | 174 |
| | **WebAssembly, 1,200 px** | 900 x 1200 | 1,423 | **91** | 2,617 | **42** |
| Screenshot, 1080 x 2400, PNG | Canvas, 900 px (before this task) | 405 x 900 | 1,061 | 32 | 119 | 54 |
| | Canvas, 1,200 px | 540 x 1200 | 1,061 | 50 | 120 | 62 |
| | **WebAssembly, 1,200 px** | 540 x 1200 | 1,061 | **40** | 1,311 | **18** |

## What it means

- At the same size in pixels, the file of WebAssembly is **19 % to 24 % lighter**.
- WebAssembly is **slower**: about 1.2 to 1.4 s for a photo of 12 megapixels, against less than 0.2 s. The canvas uses code of the browser itself. The time includes starting the worker and the codecs for each photo.
- The page does not notice it: the work is in a Web Worker, and the longest block is 7 ms on the computer, against 93 ms, and 42 ms on the phone, against 174 ms.
- **The phone takes about twice as long as the computer:** 2.2 to 2.6 s for a photo of 12 megapixels. The size of the files is the same, and the turned photo comes out standing (900 x 1200).
- The first photo also downloads the codecs: about 505 KB for a JPEG, before compression. Nobody else downloads them.

The first version took 2.3 to 2.6 s. The resize converted every colour to linear light; without that step (`linearRGB: false`) it takes about half in total, and the canvas does not do it either.

The two photos of 12 megapixels were made for this test by enlarging pictures of the sample data and adding noise. Real photos of a phone have more detail and weigh more.

## Measure on a phone

1. Connect the phone and the computer to the same Wi-Fi.
2. In `apps/web`, run `npx vite --host`. It shows a `Network` address.
3. On the phone, open that address followed by `/tools/photo-measure.html` and choose three photos: landscape, turned and a screenshot. The page is not part of the build.
4. Use the same three photos on the computer, and copy both tables here.
