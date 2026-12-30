# Photo of an item: canvas and WebAssembly, 2026-12-27

GPW-155, criterion 5: the same three photos in both ways. **The Android phone is not measured yet.** The photo is still a preview: the API does not save it.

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

## What it means

- At the same size in pixels, the file of WebAssembly is **19 % to 24 % lighter**.
- WebAssembly is **slower**: about 1.2 to 1.4 s for a photo of 12 megapixels, against less than 0.2 s. The canvas uses code of the browser itself. The time includes starting the worker and the codecs for each photo.
- The page does not notice it: the work is in a Web Worker, and the longest block is 7 ms, against 93 ms.
- The first photo also downloads the codecs: about 505 KB for a JPEG, before compression. Nobody else downloads them.

The first version took 2.3 to 2.6 s. The resize converted every colour to linear light; without that step (`linearRGB: false`) it takes about half in total, and the canvas does not do it either.

The two photos of 12 megapixels were made for this test by enlarging pictures of the sample data and adding noise. Real photos of a phone have more detail and weigh more.

## Measure on a phone

1. Connect the phone and the computer to the same Wi-Fi.
2. In `apps/web`, run `npx vite --host`. It shows a `Network` address.
3. On the phone, open that address followed by `/tools/photo-measure.html` and choose three photos: landscape, turned and a screenshot. The page is not part of the build.
4. Use the same three photos on the computer, and copy both tables here.
