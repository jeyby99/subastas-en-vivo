/**
 * Shrinks a photo chosen by the seller to a small JPEG data URL, so the prototype can keep it in
 * localStorage. The real app uploads the original file to the API instead (Sprint 3 backlog).
 */
export async function shrinkPhoto(file: File, maxSide = 900, quality = 0.75): Promise<string> {
  if (!file.type.startsWith('image/')) throw new Error('Elige un archivo de imagen.');
  const bitmap = await createImageBitmap(file);
  const scale = Math.min(1, maxSide / Math.max(bitmap.width, bitmap.height));
  const canvas = document.createElement('canvas');
  canvas.width = Math.round(bitmap.width * scale);
  canvas.height = Math.round(bitmap.height * scale);
  canvas.getContext('2d')!.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
  bitmap.close();
  return canvas.toDataURL('image/jpeg', quality);
}
