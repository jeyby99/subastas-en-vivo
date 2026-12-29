import { expect, test } from './fixtures';

// Functional and end-to-end checks of the main buyer flow, run in a real browser
// against the built app (the same Docker image that is pushed to Docker Hub).
// Every test also fails on a Content-Security-Policy violation (see fixtures.ts).

test('the health endpoint reports UP', async ({ request }) => {
  const response = await request.get('/health');
  expect(response.ok()).toBeTruthy();
  expect(await response.json()).toEqual({ status: 'UP' });
});

// GPW-200: the load balancer must see that the API of an instance is down.
test('the health check of the load balancer fails without an API', async ({ request }) => {
  test.skip(!process.env.E2E_BASE_URL, 'Only the web image (Nginx) has this address, not vite preview.');
  // No API runs next to the image here. The app page with a 200 would look like a healthy instance.
  const response = await request.get('/health/api');
  expect(response.status()).toBe(502);
  expect(response.headers()['x-instance']).toMatch(/^\w+/);
});

test('the web image sends a strict Content-Security-Policy', async ({ request }) => {
  test.skip(!process.env.E2E_BASE_URL, 'Only the web image (Nginx) sends the header, not vite preview.');
  for (const path of ['/subastas', '/health', '/assets/missing-chunk-0000.js']) {
    const policy = (await request.get(path)).headers()['content-security-policy'] ?? '';
    // The only other origin that may run scripts is Stripe, for the card fields (GPW-66).
    expect(policy, path).toContain("script-src 'self' 'wasm-unsafe-eval' https://js.stripe.com https://*.js.stripe.com;");
    expect(policy, path).toContain("object-src 'none'");
    expect(policy, path).toContain("frame-ancestors 'none'");
    // WebAssembly is the only exception (GPW-155).
    expect(policy.replace("'wasm-unsafe-eval'", ''), path).not.toContain('unsafe');
  }
});

// GPW-121: Cloudflare calls the server over HTTP and says in CF-Visitor what the visitor used.
const cloudflareVisitor = (scheme: 'http' | 'https') => ({ 'CF-Visitor': JSON.stringify({ scheme }) });

test('a visitor who comes to the domain over HTTP is sent to HTTPS', async ({ request }) => {
  test.skip(!process.env.E2E_BASE_URL, 'Only the web image (Nginx) redirects, not vite preview.');
  const response = await request.get('/subastas?q=bici', { headers: cloudflareVisitor('http'), maxRedirects: 0 });

  expect(response.status()).toBe(301);
  expect(response.headers()['location']).toMatch(/^https:\/\/[^/]+\/subastas\?q=bici$/);
});

test('only a visitor over HTTPS gets HSTS, and nobody else is redirected', async ({ request }) => {
  test.skip(!process.env.E2E_BASE_URL, 'Only the web image (Nginx) sends the header, not vite preview.');
  const secure = await request.get('/subastas', { headers: cloudflareVisitor('https'), maxRedirects: 0 });
  expect(secure.status()).toBe(200);
  expect(secure.headers()['strict-transport-security']).toBe('max-age=31536000');

  // The health checks, CloudFront and the fixed IP do not send CF-Visitor.
  const direct = await request.get('/subastas', { maxRedirects: 0 });
  expect(direct.status()).toBe(200);
  expect(direct.headers()['strict-transport-security']).toBeUndefined();
});

test('the policy lets the page reach /api and /ws on its own origin', async ({ page }) => {
  // connect-src 'self' (GPW-122) relies on /api and /ws being on the page's origin in every
  // environment. A blocked request or socket also reports a violation, which fails the test.
  test.skip(!process.env.E2E_BASE_URL, 'Only the web image (Nginx) sends the header, not vite preview.');
  await page.goto('/subastas');
  const outcome = await page.evaluate(async () => {
    const api = await fetch('/api/auctions').then(
      (response) => `HTTP ${response.status}`,
      () => 'blocked',
    );
    const ws = await new Promise<string>((resolve) => {
      try {
        const socket = new WebSocket(`${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws`);
        socket.onopen = () => {
          socket.close();
          resolve('open');
        };
        socket.onerror = () => resolve('closed by the server');
        setTimeout(() => resolve('no answer'), 5_000);
      } catch {
        resolve('blocked');
      }
    });
    return { api, ws };
  });
  // Without an API next to the web image, Nginx answers 502: the browser still sent both requests.
  expect(outcome.api).not.toBe('blocked');
  expect(outcome.ws).not.toBe('blocked');
});

test('a missing built file answers 404, not the app page', async ({ request }) => {
  // A chunk from a previous release must not come back as index.html (see apps/web/nginx.conf).
  const response = await request.get('/assets/missing-chunk-0000.js');
  expect(response.status()).toBe(404);
  expect(await response.text()).not.toContain('<div id="root">');
  expect(response.headers()['x-content-type-options']).toBe('nosniff');
});

test('a visitor browses the open auctions and filters by search', { tag: '@mock-data' }, async ({ page }) => {
  await page.goto('/');
  await expect(page).toHaveURL(/\/subastas$/);
  await expect(page.getByRole('heading', { name: 'En vivo ahora' })).toBeVisible();
  await expect(page.getByText('Cámara de rollo vintage')).toBeVisible();

  await page.goto('/subastas?q=guitarra');
  await expect(page.getByText('Guitarra acústica')).toBeVisible();
  await expect(page.getByText('Cámara de rollo vintage')).toHaveCount(0);
});

test('a deep link to an auction works after a page reload', { tag: '@mock-data' }, async ({ page }) => {
  await page.goto('/subastas');
  await page.getByText('Cámara de rollo vintage').click();
  await expect(page.getByRole('heading', { level: 1, name: 'Cámara de rollo vintage' })).toBeVisible();

  await page.reload();
  await expect(page.getByRole('heading', { level: 1, name: 'Cámara de rollo vintage' })).toBeVisible();
});

test('a buyer signs in and places a valid bid', { tag: '@mock-data' }, async ({ page }) => {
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

test('the app works on a plain http page, without a secure context', { tag: '@mock-data' }, async ({ page }) => {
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
