import { expect, test } from '@playwright/test';

// Functional and end-to-end checks of the main buyer flow, run in a real browser
// against the built app (the same Docker image that is pushed to Docker Hub).

test('the health endpoint reports UP', async ({ request }) => {
  const response = await request.get('/health');
  expect(response.ok()).toBeTruthy();
  expect(await response.json()).toEqual({ status: 'UP' });
});

test('a missing built file answers 404, not the app page', async ({ request }) => {
  // A chunk from a previous release must not come back as index.html (see apps/web/nginx.conf).
  const response = await request.get('/assets/missing-chunk-0000.js');
  expect(response.status()).toBe(404);
  expect(await response.text()).not.toContain('<div id="root">');
  expect(response.headers()['x-content-type-options']).toBe('nosniff');
});

test('a visitor browses the open auctions and filters by search', async ({ page }) => {
  await page.goto('/');
  await expect(page).toHaveURL(/\/subastas$/);
  await expect(page.getByRole('heading', { name: 'En vivo ahora' })).toBeVisible();
  await expect(page.getByText('Cámara de rollo vintage')).toBeVisible();

  await page.goto('/subastas?q=guitarra');
  await expect(page.getByText('Guitarra acústica')).toBeVisible();
  await expect(page.getByText('Cámara de rollo vintage')).toHaveCount(0);
});

test('a deep link to an auction works after a page reload', async ({ page }) => {
  await page.goto('/subastas');
  await page.getByText('Cámara de rollo vintage').click();
  await expect(page.getByRole('heading', { level: 1, name: 'Cámara de rollo vintage' })).toBeVisible();

  await page.reload();
  await expect(page.getByRole('heading', { level: 1, name: 'Cámara de rollo vintage' })).toBeVisible();
});

test('a buyer signs in and places a valid bid', async ({ page }) => {
  await page.goto('/ingresar');
  await page.getByRole('button', { name: 'Comprador' }).click();
  await page.getByRole('button', { name: 'Ingresar' }).click();
  // Signing in redirects to the auction list; wait for it before going on.
  await expect(page).toHaveURL(/\/subastas$/);

  await page.getByText('Cámara de rollo vintage').click();
  const panel = page.getByRole('complementary', { name: 'Panel de pujas' });

  await panel.getByLabel('Monto de tu puja en dólares').fill('50');
  await panel.getByRole('button', { name: /^Pujar/ }).click();
  await expect(panel.getByText(/La puja mínima es/)).toBeVisible();

  await panel.getByLabel('Monto de tu puja en dólares').fill('150');
  await panel.getByRole('button', { name: /^Pujar/ }).click();
  await expect(panel.getByRole('status')).toContainText('Vas ganando');
});

test('the app works on a plain http page, without a secure context', async ({ page }) => {
  // QA is served over http on a public IP, where browsers hide crypto.subtle and crypto.randomUUID.
  // CI runs on 127.0.0.1, which counts as secure, so remove them here to reproduce QA.
  await page.addInitScript(() => {
    Object.defineProperty(Crypto.prototype, 'subtle', { get: () => undefined, configurable: true });
    Object.defineProperty(Crypto.prototype, 'randomUUID', { value: undefined, configurable: true });
  });
  const errors: string[] = [];
  page.on('pageerror', (error) => errors.push(error.message));

  await page.goto('/ingresar');
  await page.getByRole('button', { name: 'Comprador' }).click();
  await page.getByRole('button', { name: 'Ingresar' }).click();
  await expect(page).toHaveURL(/\/subastas$/);

  await page.getByText('Cámara de rollo vintage').click();
  const panel = page.getByRole('complementary', { name: 'Panel de pujas' });
  await panel.getByLabel('Monto de tu puja en dólares').fill('150');
  await panel.getByRole('button', { name: /^Pujar/ }).click();
  await expect(panel.getByRole('status')).toContainText('Vas ganando');
  expect(errors).toEqual([]);
});
