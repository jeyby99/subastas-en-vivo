import decodeJpeg from '@jsquash/jpeg/decode';
import encodeJpeg from '@jsquash/jpeg/encode';
import decodePng from '@jsquash/png/decode';
import resize from '@jsquash/resize';
import { fitSize, QUALITY, type PhotoFile } from './photoSize';

// The work on a photo, with codecs compiled to WebAssembly (GPW-155): MozJPEG in C++, PNG and resize in Rust.
// It runs in photo.worker.ts, so the screen never waits for it.

/** What the first bytes say the file is: the name and the type given by the system can be wrong. */
export function photoType(buffer: ArrayBuffer): PhotoFile['type'] | null {
  const bytes = new Uint8Array(buffer, 0, Math.min(8, buffer.byteLength));
  if (bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) return 'image/jpeg';
  if ([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a].every((byte, i) => bytes[i] === byte)) return 'image/png';
  return null;
}

/** JPEG has no transparency: what was transparent becomes white, not black. */
function onWhite({ data }: ImageData): void {
  for (let i = 0; i < data.length; i += 4) {
    const alpha = data[i + 3];
    if (alpha === 255) continue;
    for (let channel = i; channel < i + 3; channel++) data[channel] = (data[channel] * alpha + 255 * (255 - alpha)) / 255;
    data[i + 3] = 255;
  }
}

export async function processPhoto(original: ArrayBuffer): Promise<PhotoFile> {
  const type = photoType(original);
  if (!type) throw new Error('Not a JPEG or PNG file.');
  // preserveOrientation: a phone saves the photo as the sensor sees it, plus a note that says how to turn it.
  const photo = type === 'image/jpeg' ? await decodeJpeg(original, { preserveOrientation: true }) : await decodePng(original);

  const size = fitSize(photo.width, photo.height);
  const isSmaller = size.width < photo.width || size.height < photo.height;
  // Without linearRGB the resize takes about a third of the time, and mixes the colours like the canvas does.
  // Only a PNG can be transparent, so a JPEG skips that step too.
  const options = { ...size, linearRGB: false, premultiply: type === 'image/png' };
  const result = isSmaller ? await resize(photo, options) : photo;
  if (type === 'image/png') onWhite(result);

  const buffer = await encodeJpeg(result, { quality: QUALITY });
  // A small photo that was already well compressed can only get heavier: it stays as it was.
  if (!isSmaller && buffer.byteLength >= original.byteLength) return { buffer: original, type, ...size };
  return { buffer, type: 'image/jpeg', ...size };
}
