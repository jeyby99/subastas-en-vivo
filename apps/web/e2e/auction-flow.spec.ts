import { expect, test } from './fixtures';

// Functional and end-to-end checks of the main buyer flow, run in a real browser
// against the built app (the same Docker image that is pushed to Docker Hub).
// Every test also fails on a Content-Security-Policy violation (see fixtures.ts).

test('the health endpoint reports UP', async ({ request }) => {
  const response = await request.get('/health');
  expect(response.ok()).toBeTruthy();
  expect(await response.json()).toEqual({ status: 'UP' });
});

test('the web image sends a strict Content-Security-Policy', async ({ request }) => {
  test.skip(!process.env.E2E_BASE_URL, 'Only the web image (Nginx) sends the header, not vite preview.');
  for (const path of ['/subastas', '/health']) {
    const policy = (await request.get(path)).headers()['content-security-policy'] ?? '';
    expect(policy, path).toContain("script-src 'self';");
    expect(policy, path).toContain("object-src 'none'");
    expect(policy, path).toContain("frame-ancestors 'none'");
    expect(policy, path).not.toContain('unsafe');
  }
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
