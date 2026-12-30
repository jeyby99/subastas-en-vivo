// Compares the canvas used before GPW-155 with WebAssembly, on this device. It is not part of the build:
// open it with the development server, as docs/release/2026-12-27-photo-wasm.md explains.
import { shrinkWithCanvas, shrinkWithWasm, type ShrunkPhoto } from '../src/lib/image';

const ROUNDS = 5;
const ways: Array<[string, (file: File) => Promise<ShrunkPhoto>]> = [
  ['Canvas, 900 px (before)', (file) => shrinkWithCanvas(file, 900)],
  ['Canvas, 1200 px', (file) => shrinkWithCanvas(file)],
  ['WebAssembly, 1200 px', shrinkWithWasm],
];

const median = (values: number[]) => [...values].sort((a, b) => a - b)[Math.floor(values.length / 2)];

/** Runs the work while a timer ticks: the longest pause between two ticks is how long the page was blocked. */
async function measure(work: () => Promise<ShrunkPhoto>) {
  let longest = 0;
  let last = performance.now();
  const timer = setInterval(() => {
    const now = performance.now();
    longest = Math.max(longest, now - last);
    last = now;
  }, 4);
  const start = performance.now();
  const photo = await work();
  const time = performance.now() - start;
  clearInterval(timer);
  return { photo, time, blocked: Math.max(longest, performance.now() - last) };
}

document.querySelector('input')!.addEventListener('change', async (event) => {
  const files = [...((event.target as HTMLInputElement).files ?? [])];
  const state = document.querySelector('#state')!;
  const body = document.querySelector('tbody')!;
  body.replaceChildren();
  for (const file of files) {
    for (const [name, work] of ways) {
      state.textContent = `${file.name}: ${name}…`;
      const rounds = [];
      for (let round = 0; round < ROUNDS; round++) rounds.push(await measure(() => work(file)));
      const { photo } = rounds[0];
      const row = body.insertRow();
      for (const cell of [
        file.name,
        `${name} [${photo.engine}]`,
        `${photo.width} x ${photo.height}`,
        Math.round(file.size / 1024),
        Math.round(photo.bytes / 1024),
        Math.round(median(rounds.map((one) => one.time))),
        Math.round(median(rounds.map((one) => one.blocked))),
      ]) {
        row.insertCell().textContent = String(cell);
      }
    }
  }
  state.textContent = `Done. ${navigator.userAgent}`;
});
