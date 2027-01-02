import { expect, it } from 'vitest';
import { createMockApi } from './mockApi';

it('suggests a fixed text without looking at the photo (GPW-152)', async () => {
  const api = createMockApi({ latencyMs: 0 });
  const { token } = await api.register({ displayName: 'Ana', email: 'ana@test.local', password: 'secreto123', city: 'Quito' });

  const suggestion = await api.suggestText(token, new Blob(['a']));

  expect(suggestion.title.length).toBeGreaterThanOrEqual(3);
  expect(suggestion.description).toContain('ejemplo');
  expect(await api.suggestText(token, new Blob(['b']))).toEqual(suggestion);
  await expect(api.suggestText('not-a-session', new Blob(['a']))).rejects.toMatchObject({ code: 'UNAUTHORIZED' });
});
