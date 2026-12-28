// Apart from photo.ts, so the page can use it without downloading the codecs (GPW-155).

export const MAX_SIDE = 1200;
export const QUALITY = 75;

export interface PhotoFile {
  buffer: ArrayBuffer;
  type: 'image/jpeg' | 'image/png';
  width: number;
  height: number;
}

/** The size that fits in a square of `maxSide`, with the same proportions. It never makes a photo larger. */
export function fitSize(width: number, height: number, maxSide = MAX_SIDE): { width: number; height: number } {
  const scale = Math.min(1, maxSide / Math.max(width, height));
  return { width: Math.max(1, Math.round(width * scale)), height: Math.max(1, Math.round(height * scale)) };
}
