// @vitest-environment node
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { resolve } from 'node:path';
import decodeJpeg, { init as initJpegDecoder } from '@jsquash/jpeg/decode';
import { init as initJpegEncoder } from '@jsquash/jpeg/encode';
import { init as initPng } from '@jsquash/png/decode';
import { initResize } from '@jsquash/resize';
import { beforeAll, describe, expect, it } from 'vitest';
import { photoType, processPhoto } from './photo';
import { fitSize } from './photoSize';

// GPW-155: the real codecs on the photos of e2e/photos. Node reads the .wasm files from disk; the browser downloads them.
const read = (path: string): ArrayBuffer => new Uint8Array(readFileSync(path)).buffer;
const photo = (name: string) => read(resolve(__dirname, '../../e2e/photos', name));

/** Colour of one point, given as a part of the width and of the height. */
async function colourAt(buffer: ArrayBuffer, x: number, y: number): Promise<number[]> {
  const { data, width, height } = await decodeJpeg(buffer);
  const start = (Math.floor(y * height) * width + Math.floor(x * width)) * 4;
  return [...data.slice(start, start + 3)];
}

const isNear = (colour: number[], expected: number[]) => colour.every((value, i) => Math.abs(value - expected[i]) < 12);

beforeAll(async () => {
  globalThis.ImageData ??= class {
    constructor(readonly data: Uint8ClampedArray, readonly width: number, readonly height: number) {}
  } as unknown as typeof ImageData;
  const require = createRequire(import.meta.url);
  const codec = (path: string) => WebAssembly.compile(read(require.resolve(path)));
  await initJpegDecoder(await codec('@jsquash/jpeg/codec/dec/mozjpeg_dec.wasm'));
  await initJpegEncoder(await codec('@jsquash/jpeg/codec/enc/mozjpeg_enc.wasm'));
  await initPng(await codec('@jsquash/png/codec/pkg/squoosh_png_bg.wasm'));
  await initResize(await codec('@jsquash/resize/lib/resize/pkg/squoosh_resize_bg.wasm'));
});

describe('processPhoto (GPW-155)', () => {
  it('makes a photo of 12 megapixels fit in 1,200 px and weigh less', async () => {
    const original = photo('large.jpg');
    const result = await processPhoto(original);
    expect(result).toMatchObject({ type: 'image/jpeg', width: 1200, height: 900 });
    expect(await decodeJpeg(result.buffer)).toMatchObject({ width: 1200, height: 900 });
    expect(result.buffer.byteLength).toBeLessThan(original.byteLength);
  });

  it('does not enlarge a small photo nor make it heavier', async () => {
    const original = photo('small.jpg');
    const result = await processPhoto(original);
    expect(result).toMatchObject({ width: 400, height: 300 });
    expect(result.buffer.byteLength).toBeLessThanOrEqual(original.byteLength);
  });

  it('turns a photo taken with the phone upright', async () => {
    // The file is 1600 x 1200, red on the left; its note says to turn it to the right, so red goes on top.
    const { buffer, width, height } = await processPhoto(photo('turned.jpg'));
    expect([width, height]).toEqual([900, 1200]);
    expect(await colourAt(buffer, 0.5, 0.25)).toSatisfy((colour: number[]) => isNear(colour, [240, 68, 56]));
    expect(await colourAt(buffer, 0.5, 0.75)).toSatisfy((colour: number[]) => isNear(colour, [31, 69, 214]));
  });

  it('puts a transparent PNG on white', async () => {
    const { buffer, type, width, height } = await processPhoto(photo('transparent.png'));
    expect({ type, width, height }).toEqual({ type: 'image/jpeg', width: 1200, height: 600 });
    expect(await colourAt(buffer, 0.02, 0.02)).toSatisfy((colour: number[]) => isNear(colour, [255, 255, 255]));
    expect(await colourAt(buffer, 0.5, 0.5)).toSatisfy((colour: number[]) => isNear(colour, [18, 183, 106]));
  });

  it('refuses a file that is not a photo', async () => {
    await expect(processPhoto(new TextEncoder().encode('hello').buffer as ArrayBuffer)).rejects.toThrow('Not a JPEG or PNG');
  });
});

describe('fitSize', () => {
  it.each([
    [4000, 3000, 1200, 900],
    [3000, 4000, 900, 1200],
    [1200, 1200, 1200, 1200],
    [400, 300, 400, 300],
    [5000, 1, 1200, 1],
  ])('%i x %i becomes %i x %i', (width, height, newWidth, newHeight) => {
    expect(fitSize(width, height)).toEqual({ width: newWidth, height: newHeight });
  });
});

it('photoType reads the file, not its name', () => {
  expect(photoType(photo('small.jpg'))).toBe('image/jpeg');
  expect(photoType(photo('transparent.png'))).toBe('image/png');
  expect(photoType(new ArrayBuffer(0))).toBeNull();
});
