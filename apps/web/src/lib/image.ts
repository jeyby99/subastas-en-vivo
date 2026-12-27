import { fitSize, MAX_SIDE, QUALITY, type PhotoFile } from './photoSize';
import type { PhotoAnswer } from './photo.worker';

/** Which code did the work. The canvas is never measured or shown as WebAssembly (GPW-155). */
export type PhotoEngine = 'wasm' | 'canvas';

export interface ShrunkPhoto {
  /** `data:` address, for the preview and for the sample data in localStorage. */
  url: string;
  engine: PhotoEngine;
  width: number;
  height: number;
  bytes: number;
}

function toDataUrl(blob: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result as string);
    reader.onerror = () => reject(reader.error ?? new Error('The photo could not be read.'));
    reader.readAsDataURL(blob);
  });
}

/** One worker per photo: closing it gives back the memory of the open photo, about 48 MB for 12 megapixels. */
function runWorker(buffer: ArrayBuffer): Promise<PhotoFile> {
  // The browser downloads the worker and the codecs here, not when the page opens.
  const worker = new Worker(new URL('./photo.worker.ts', import.meta.url), { type: 'module' });
  return new Promise<PhotoFile>((resolve, reject) => {
    worker.onmessage = ({ data }: MessageEvent<PhotoAnswer>) =>
      'photo' in data ? resolve(data.photo) : reject(new Error(data.error));
    worker.onerror = () => reject(new Error('The photo worker failed.'));
    worker.postMessage(buffer, [buffer]);
  }).finally(() => worker.terminate());
}

export async function shrinkWithWasm(file: File): Promise<ShrunkPhoto> {
  const { buffer, type, width, height } = await runWorker(await file.arrayBuffer());
  return { url: await toDataUrl(new Blob([buffer], { type })), engine: 'wasm', width, height, bytes: buffer.byteLength };
}

/** The way used before GPW-155. It stays for a browser without WebAssembly and for other formats, such as WebP. */
export async function shrinkWithCanvas(file: File, maxSide = MAX_SIDE, quality = QUALITY): Promise<ShrunkPhoto> {
  const bitmap = await createImageBitmap(file);
  const { width, height } = fitSize(bitmap.width, bitmap.height, maxSide);
  const isSmaller = width < bitmap.width || height < bitmap.height;
  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  const context = canvas.getContext('2d')!;
  context.fillStyle = 'white';
  context.fillRect(0, 0, width, height);
  context.drawImage(bitmap, 0, 0, width, height);
  bitmap.close();
  const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, 'image/jpeg', quality / 100));
  if (!blob) throw new Error('The canvas gave no image.');
  const result = !isSmaller && blob.size >= file.size ? file : blob; // never heavier than the original
  return { url: await toDataUrl(result), engine: 'canvas', width, height, bytes: result.size };
}

/** Makes the photo chosen by the seller small: 1,200 px at most on the long side, in JPEG (GPW-155). */
export async function shrinkPhoto(file: File): Promise<ShrunkPhoto> {
  if (!file.type.startsWith('image/')) throw new Error('Elige un archivo de imagen.');
  try {
    return await shrinkWithWasm(file);
  } catch (caught) {
    console.warn('The photo was not processed with WebAssembly:', caught);
    return shrinkWithCanvas(file);
  }
}
