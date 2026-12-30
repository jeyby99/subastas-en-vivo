// Turns the two drawings of docs/design/logo into the icons of the web, the landing page, Windows, macOS
// and Android (GPW-244). Change the drawings, run this and commit the result:
//   node scripts/render-logo.cjs     (needs the Chromium of Playwright)
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

const root = path.join(__dirname, '..');
const read = (name) => fs.readFileSync(path.join(root, 'docs/design/logo', name), 'utf8');
const full = read('logo.svg'); // from 48 px
const simple = read('logo-simple.svg'); // less detail, for the browser tab and the headers

const BOX = /<rect id="box"[^>]*>/;
const CENTER = 627; // the drawing is 1086 units wide, from 84 to 1170

const badge = (x, y, width) =>
  `<g transform="translate(${x} ${y}) scale(${width / 100})"><rect x="2" y="2" width="96" height="60" rx="13" fill="#D92D2D" stroke="#fff" stroke-width="4"/>` +
  `<text x="50" y="48" text-anchor="middle" font-family="Arial,sans-serif" font-weight="700" font-size="45" fill="#fff">QA</text></g>`;
const withBadge = (svg, ...place) => svg.replace('</svg>', `${badge(...place)}</svg>`);

// Same drawing on a square that fills the image: the system cuts it with its own shape.
const maskable = full
  .replace(BOX, '$&<g transform="translate(62.7 62.7) scale(.9)">')
  .replace(/ rx="250"/, '')
  .replace('</svg>', '</g></svg>');

// Android foreground: 108 dp without the box, with the drawing inside the central circle of 66 dp.
const DRAWING = 960; // units across the circle that holds the whole drawing
const side = (DRAWING * 108) / 66;
const foreground = full
  .replace(BOX, '')
  .replace(/viewBox="[^"]*"/, `viewBox="${CENTER - side / 2} ${CENTER - side / 2} ${side} ${side}"`);

const res = 'apps/mobile/android/app/src/main/res';
const densities = { mdpi: 108, hdpi: 162, xhdpi: 216, xxhdpi: 324, xxxhdpi: 432 };
const images = [
  ['apps/web/public/icons/icon-192.png', full, 192],
  ['apps/web/public/icons/icon-512.png', full, 512],
  ['apps/web/public/icons/icon-maskable-512.png', maskable, 512],
  ['apps/desktop/icons/icon-qa.png', withBadge(full, 620, 790, 520), 512],
  ...Object.entries(densities).flatMap(([density, size]) => [
    [`${res}/mipmap-${density}/ic_launcher_foreground.png`, foreground, size],
    [`${res}/mipmap-${density}/ic_launcher_qa_foreground.png`, withBadge(foreground, 477, 885, 300), size],
  ]),
];

(async () => {
  for (const file of ['apps/web/public/icon.svg', 'apps/landing/public/favicon.svg'])
    fs.writeFileSync(path.join(root, file), simple);

  const browser = await chromium.launch({ channel: process.env.LOGO_BROWSER });
  const page = await browser.newPage();
  for (const [file, svg, size] of images) {
    await page.setViewportSize({ width: size, height: size });
    await page.setContent(`<style>*{margin:0}svg{display:block;width:100vw;height:100vh}</style>${svg}`);
    await page.screenshot({ path: path.join(root, file), omitBackground: true });
    console.log(`${file}: ${size}x${size}`);
  }
  await browser.close();
})();
