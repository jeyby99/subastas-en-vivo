import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { jpegToSend, shrinkPhoto } from './image';
import type { PhotoAnswer } from './photo.worker';

// The real codecs and the real canvas run in photo.test.ts and e2e/photo.spec.ts. Here: which way is used.
const small = new Uint8Array([1, 2, 3]).buffer;
let answer: PhotoAnswer | 'crash';
let workers: FakeWorker[];

class FakeWorker {
  onmessage: ((event: { data: PhotoAnswer }) => void) | null = null;
  onerror: (() => void) | null = null;
  terminate = vi.fn();
  constructor() {
    workers.push(this);
  }
  postMessage() {
    queueMicrotask(() => (answer === 'crash' ? this.onerror?.() : this.onmessage?.({ data: answer })));
  }
}

function photoFile(bytes: number, type = 'image/jpeg') {
  const file = new File([new Uint8Array(bytes)], 'photo', { type });
  file.arrayBuffer = () => Promise.resolve(new ArrayBuffer(bytes)); // jsdom may not have it
  return file;
}

describe('shrinkPhoto (GPW-155)', () => {
  const bitmap = { width: 2400, height: 1200, close: vi.fn() };
  const drawImage = vi.fn();
  let canvasGives: Blob | null;

  beforeEach(() => {
    workers = [];
    canvasGives = new Blob([new Uint8Array(10)], { type: 'image/jpeg' });
    Object.assign(bitmap, { width: 2400, height: 1200 });
    vi.stubGlobal('Worker', FakeWorker);
    vi.stubGlobal('createImageBitmap', vi.fn(() => Promise.resolve(bitmap)));
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue({ fillRect: vi.fn(), drawImage } as never);
    vi.spyOn(HTMLCanvasElement.prototype, 'toBlob').mockImplementation((give) => give(canvasGives));
    vi.spyOn(console, 'warn').mockImplementation(() => undefined);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    drawImage.mockReset();
  });

  it('uses WebAssembly, and closes the worker to give its memory back', async () => {
    answer = { photo: { buffer: small, type: 'image/jpeg', width: 1200, height: 600 } };
    const photo = await shrinkPhoto(photoFile(100));
    expect(photo).toEqual({ url: 'data:image/jpeg;base64,AQID', engine: 'wasm', width: 1200, height: 600, bytes: 3 });
    expect(workers).toHaveLength(1);
    expect(workers[0].terminate).toHaveBeenCalledOnce();
    expect(drawImage).not.toHaveBeenCalled();
  });

  it.each<[string, PhotoAnswer | 'crash']>([
    ['answers with an error', { error: 'Not a JPEG or PNG file.' }],
    ['cannot start', 'crash'],
  ])('uses the canvas, and says so, when the worker %s', async (_, given) => {
    answer = given;
    const photo = await shrinkPhoto(photoFile(100));
    expect(photo).toMatchObject({ engine: 'canvas', width: 1200, height: 600, bytes: 10 });
    expect(workers[0].terminate).toHaveBeenCalledOnce();
    expect(bitmap.close).toHaveBeenCalled();
  });

  it('keeps a small photo that the canvas would make heavier', async () => {
    answer = 'crash';
    Object.assign(bitmap, { width: 300, height: 200 });
    expect(await shrinkPhoto(photoFile(5))).toMatchObject({ width: 300, height: 200, bytes: 5 });
  });

  it('fails when the canvas gives no image either', async () => {
    answer = 'crash';
    canvasGives = null;
    await expect(shrinkPhoto(photoFile(100))).rejects.toThrow('The canvas gave no image.');
  });

  it('refuses a file that is not an image, without starting a worker', async () => {
    await expect(shrinkPhoto(photoFile(5, 'text/plain'))).rejects.toThrow('Elige un archivo de imagen.');
    expect(workers).toHaveLength(0);
  });

  describe('jpegToSend (GPW-152)', () => {
    const PNG = 'data:image/png;base64,AQID';

    it('draws the photo again, so it is a JPEG without the notes of the camera', async () => {
      const jpeg = await jpegToSend(PNG);

      expect(jpeg).toBe(canvasGives);
      expect(drawImage).toHaveBeenCalledWith(bitmap, 0, 0, 1200, 600);
      expect(bitmap.close).toHaveBeenCalled();
    });

    it('lowers the quality until it has the 700 KB that the API accepts', async () => {
      const sizes = [900_000, 700 * 1024];
      const toBlob = vi
        .spyOn(HTMLCanvasElement.prototype, 'toBlob')
        .mockImplementation((give) => give(new Blob([new Uint8Array(sizes.shift()!)], { type: 'image/jpeg' })));

      expect((await jpegToSend(PNG)).size).toBe(700 * 1024);
      expect(toBlob).toHaveBeenCalledTimes(2);
    });

    it('fails when it is still too heavy, or the canvas gives nothing', async () => {
      canvasGives = new Blob([new Uint8Array(700 * 1024 + 1)]);
      await expect(jpegToSend(PNG)).rejects.toThrow();
      canvasGives = null;
      await expect(jpegToSend(PNG)).rejects.toThrow();
    });
  });
});
