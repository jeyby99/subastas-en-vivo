// Turns the .svg files of this folder into the images of the installers (GPW-221):
// .bmp for the Windows setup and .png for the macOS window.
//   node apps/desktop/installer/render-images.cjs     (needs the Chromium of Playwright)
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

// The Windows images are twice the size that NSIS draws, so they stay sharp on screens with 150% or 200% scale.
const images = [
  { source: 'sidebar.svg', output: 'sidebar.bmp', scale: 2 },
  { source: 'header.svg', output: 'header.bmp', scale: 2 },
  { source: 'dmg.svg', output: 'dmg.png', scale: 1 },
  { source: 'dmg.svg', output: 'dmg@2x.png', scale: 2 },
];

// 24 bits without transparency, the only format that NSIS reads. Rows go from the bottom to the top.
function toBmp(width, height, rgba) {
  const row = Math.ceil((width * 3) / 4) * 4;
  const file = Buffer.alloc(54 + row * height);
  file.write('BM');
  file.writeUInt32LE(file.length, 2);
  file.writeUInt32LE(54, 10);
  file.writeUInt32LE(40, 14);
  file.writeInt32LE(width, 18);
  file.writeInt32LE(height, 22);
  file.writeUInt16LE(1, 26);
  file.writeUInt16LE(24, 28);
  for (let y = 0; y < height; y++)
    for (let x = 0; x < width; x++) {
      const from = (y * width + x) * 4;
      const to = 54 + (height - 1 - y) * row + x * 3;
      file[to] = rgba[from + 2];
      file[to + 1] = rgba[from + 1];
      file[to + 2] = rgba[from];
    }
  return file;
}

(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage();
  for (const { source, output, scale } of images) {
    const svg = fs.readFileSync(path.join(__dirname, source), 'utf8');
    const drawn = await page.evaluate(
      async ({ svg, scale }) => {
        const image = new Image();
        image.src = `data:image/svg+xml,${encodeURIComponent(svg)}`;
        await image.decode();
        const [width, height] = [image.width * scale, image.height * scale];
        const canvas = Object.assign(document.createElement('canvas'), { width, height });
        const context = canvas.getContext('2d');
        context.drawImage(image, 0, 0, width, height);
        const rgba = [...context.getImageData(0, 0, width, height).data];
        return { width, height, rgba, png: canvas.toDataURL('image/png').split(',')[1] };
      },
      { svg, scale },
    );
    const { width, height, rgba, png } = drawn;
    const file = output.endsWith('.bmp') ? toBmp(width, height, rgba) : Buffer.from(png, 'base64');
    fs.writeFileSync(path.join(__dirname, output), file);
    console.log(`${output}: ${width}x${height}`);
  }
  await browser.close();
})();
