import type { Page } from '@playwright/test';
import { fileURLToPath } from 'node:url';
import { expect, test } from './fixtures';

// GPW-155: the photo of the publish form, with the codecs in WebAssembly. fixtures.ts fails on any CSP error.

const photo = (name: string) => fileURLToPath(new URL(`./photos/${name}`, import.meta.url));
const chosen = (page: Page) => page.getByAltText('Foto elegida');

async function openPublish(page: Page) {
  await page.goto('/ingresar');
  await page.getByRole('button', { name: 'Vendedora de la cámara' }).click();
  await page.getByRole('button', { name: 'Ingresar' }).click();
  await expect(page).toHaveURL(/\/subastas$/);
  await page.goto('/vender');
  await expect(page.getByLabel('Título')).toBeVisible();
}

const sizeOf = (page: Page) =>
  chosen(page).evaluate(async (image: HTMLImageElement) => {
    await image.decode();
    return [image.naturalWidth, image.naturalHeight];
  });

for (const [file, size] of [
  ['large.jpg', [1200, 900]],
  ['small.jpg', [400, 300]],
  ['turned.jpg', [900, 1200]],
  ['transparent.png', [1200, 600]],
] as const) {
  test(`WebAssembly prepares ${file}`, { tag: '@mock-data' }, async ({ page }) => {
    await openPublish(page);
    await page.locator('input[type=file]').setInputFiles(photo(file));
    await expect(chosen(page)).toHaveAttribute('data-engine', 'wasm');
    expect(await sizeOf(page)).toEqual(size);
  });
}

test('a suggestion fills the texts that the seller did not write (GPW-152)', { tag: '@mock-data' }, async ({ page }) => {
  await openPublish(page);
  const suggest = page.getByRole('button', { name: 'Sugerir con IA' });
  await expect(suggest).toBeDisabled();
  await page.locator('input[type=file]').setInputFiles(photo('transparent.png'));
  await expect(chosen(page)).toBeVisible();
  await page.getByLabel('Título').fill('Mi guitarra');
  await suggest.click();

  await expect(page.getByText('Revísalo antes de publicar.')).toBeVisible();
  await expect(page.getByLabel('Descripción')).toHaveValue(/^Texto de ejemplo/);
  await expect(page.getByLabel('Título')).toHaveValue('Mi guitarra');
});

test('the codecs are downloaded only when a photo is chosen (criterion 6)', { tag: '@mock-data' }, async ({ page, context }) => {
  const codecs: string[] = [];
  context.on('request', (request) => {
    if (/\.wasm|photo\.worker/.test(request.url())) codecs.push(request.url());
  });
  await openPublish(page);
  await page.waitForLoadState('networkidle');
  expect(codecs).toEqual([]);
  await page.locator('input[type=file]').setInputFiles(photo('small.jpg'));
  await expect(chosen(page)).toBeVisible();
  expect(codecs.some((url) => url.includes('photo.worker'))).toBe(true);
});

test('a broken photo is explained and the form keeps its data (criterion 4)', { tag: '@mock-data' }, async ({ page }) => {
  await openPublish(page);
  await page.getByLabel('Título').fill('Guitarra acústica');
  await page.locator('input[type=file]').setInputFiles(photo('broken.jpg'));
  await expect(page.getByRole('alert')).toContainText('No pudimos leer esa imagen');
  await expect(page.getByLabel('Título')).toHaveValue('Guitarra acústica');
  await expect(page.getByRole('button', { name: 'Publicar artículo' })).toBeEnabled();
});

test('without the WebAssembly worker the canvas does the work', { tag: '@mock-data' }, async ({ page }) => {
  await page.addInitScript(() => {
    Object.defineProperty(window, 'Worker', { value: undefined });
  });
  await openPublish(page);
  await page.locator('input[type=file]').setInputFiles(photo('turned.jpg'));
  await expect(chosen(page)).toHaveAttribute('data-engine', 'canvas');
  expect(await sizeOf(page)).toEqual([900, 1200]);
});
