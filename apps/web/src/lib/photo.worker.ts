import { processPhoto } from './photo';
import type { PhotoFile } from './photoSize';

export type PhotoAnswer = { photo: PhotoFile } | { error: string };

// No "webworker" library in tsconfig: it clashes with the DOM one that the rest of the app uses.
const worker = self as unknown as {
  onmessage: ((event: MessageEvent<ArrayBuffer>) => void) | null;
  postMessage(answer: PhotoAnswer, transfer?: Transferable[]): void;
};

async function answer(original: ArrayBuffer): Promise<void> {
  try {
    const photo = await processPhoto(original);
    worker.postMessage({ photo }, [photo.buffer]);
  } catch (caught) {
    worker.postMessage({ error: String(caught) });
  }
}

worker.onmessage = ({ data }) => {
  void answer(data);
};
