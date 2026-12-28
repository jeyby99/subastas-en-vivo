import { beforeEach, describe, expect, it, vi } from 'vitest';

const { processPhoto } = vi.hoisted(() => ({ processPhoto: vi.fn() }));
vi.mock('./photo', () => ({ processPhoto }));

/** In the tests `self` is the window, so its postMessage is replaced to read the answers. */
describe('photo worker (GPW-155)', () => {
  const postMessage = vi.fn();

  beforeEach(async () => {
    vi.resetModules();
    postMessage.mockReset();
    vi.stubGlobal('postMessage', postMessage);
    await import('./photo.worker');
  });

  const send = (data: ArrayBuffer) => self.onmessage!.call(self as never, new MessageEvent('message', { data }));

  it('answers with the photo and hands over its memory instead of copying it', async () => {
    const photo = { buffer: new ArrayBuffer(3), type: 'image/jpeg', width: 4, height: 2 };
    processPhoto.mockResolvedValue(photo);
    send(new ArrayBuffer(8));
    await vi.waitFor(() => expect(postMessage).toHaveBeenCalledWith({ photo }, [photo.buffer]));
  });

  it('answers with the reason when the photo cannot be processed', async () => {
    processPhoto.mockRejectedValue(new Error('Not a JPEG or PNG file.'));
    send(new ArrayBuffer(8));
    await vi.waitFor(() => expect(postMessage).toHaveBeenCalledWith({ error: 'Error: Not a JPEG or PNG file.' }));
  });
});
