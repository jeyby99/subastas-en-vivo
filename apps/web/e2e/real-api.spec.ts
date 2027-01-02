import AxeBuilder from '@axe-core/playwright';
import type { Browser, Page, WebSocketRoute } from '@playwright/test';
import { expect, test } from './fixtures';

// GPW-236: the whole flow in the browser against the real API and database. It creates its own users
// and auction, and waits for the server to close it (about two minutes). Run it with the API of
// infra/compose.local.yml. CI does the same in api-integration.yml:
//   VITE_API_MODE=http npm run build -w live-auctions-web
//   E2E_REAL_API=true npm run test:e2e -w live-auctions-web -- real-api
test.skip(!process.env.E2E_REAL_API, 'It needs the local stack with the real API');

const run = Date.now().toString(36);
const password = `test-${run}`;

async function signUp(browser: Browser, name: string, email: string): Promise<Page> {
  const page = await (await browser.newContext()).newPage();
  await page.goto('/crear-cuenta');
  await page.getByLabel('Nombre completo').fill(name);
  await page.getByLabel('Correo electrónico').fill(email);
  await page.getByLabel('Ciudad').fill('Quito');
  await page.getByLabel('Contraseña', { exact: true }).fill(password);
  await page.getByLabel('Repite la contraseña').fill(password);
  await page.getByRole('checkbox').check();
  await page.getByRole('button', { name: 'Crear cuenta' }).click();
  await expect(page).not.toHaveURL(/crear-cuenta/);
  return page;
}

/** The value of a datetime-local field, in the time zone of the browser. */
function localTime(date: Date): string {
  return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
}

function bidPanel(page: Page) {
  return page.getByRole('complementary', { name: 'Panel de pujas' });
}

async function bid(page: Page, amount: number): Promise<void> {
  await bidPanel(page).getByLabel('Monto de tu puja en dólares').fill(String(amount));
  await bidPanel(page).getByRole('button', { name: /^Pujar/ }).click();
}

// The API of the local stack and of CI has no Stripe keys, so it answers 503 (GPW-66, criterion 6).
test('the card screen says that payments are off, and passes WCAG 2.2 AA in both themes', async ({ browser }, testInfo) => {
  const page = await signUp(browser, 'Carla Prueba', `carla.${run}-${testInfo.project.name}@example.test`);
  await page.emulateMedia({ colorScheme: 'light', reducedMotion: 'reduce' });
  await page.goto('/cuenta/tarjeta');
  await expect(page.getByText('El registro de tarjetas no está disponible en este momento.')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Reintentar' })).toBeVisible();

  for (const colorScheme of ['light', 'dark'] as const) {
    await page.emulateMedia({ colorScheme, reducedMotion: 'reduce' });
    const { violations } = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
      .options({ preload: false })
      .analyze();
    expect(violations.map((v) => v.id), colorScheme).toEqual([]);
  }
});

async function publish(seller: Page, title: string, closesAt: Date): Promise<void> {
  await seller.goto('/vender');
  await seller.getByLabel('Título').fill(title);
  await seller.getByLabel('Descripción').fill('Artículo inventado para una prueba.');
  await seller.getByLabel('Precio inicial (USD)').fill('50');
  await seller.getByLabel('Hora de cierre').fill(localTime(closesAt));
  await seller.getByRole('button', { name: 'Publicar artículo' }).click();
  await expect(seller).toHaveURL(/publicada/);
}

// GPW-78: the price moves while the buyer has no network, which is when a stale price would cost money.
test('a room that loses the network shows the bids it missed within 10 seconds', async ({ browser }, testInfo) => {
  test.setTimeout(90_000);
  const id = `${run}-${testInfo.project.name}`;
  const title = `Radio de prueba ${id}`;
  const [seller, ana, luis] = await Promise.all([
    signUp(browser, 'Valeria Prueba', `valeria.drop.${id}@example.test`),
    signUp(browser, 'Ana Prueba', `ana.drop.${id}@example.test`),
    signUp(browser, 'Luis Prueba', `luis.drop.${id}@example.test`),
  ]);
  await publish(seller, title, new Date(Date.now() + 30 * 60_000));

  // setOffline does not close a WebSocket that is already open, so this closes it, as a real drop does.
  let down = false;
  const channels = new Set<WebSocketRoute>();
  await ana.routeWebSocket(/\/ws/, (channel) => {
    if (down) return void channel.close();
    channel.connectToServer();
    channels.add(channel);
  });
  await ana.goto('/subastas');
  await ana.getByText(title).click();
  await luis.goto(ana.url());
  const button = bidPanel(ana).getByRole('button', { name: /^Pujar/ });
  await bid(ana, 50);
  await expect(ana.getByText(/Eres el mejor postor/).first()).toBeVisible();

  down = true;
  await ana.context().setOffline(true);
  for (const channel of channels) await channel.close();
  await expect(ana.getByText(/Sin conexión/).filter({ visible: true }).first()).toBeVisible();
  await expect(button).toBeDisabled();
  await bid(luis, 60);
  // The form takes the next minimum when the first bid is in, so the second amount goes after that.
  await expect(bidPanel(luis).getByRole('button', { name: /^Pujar/ })).toHaveText('Pujar $65');
  await bid(luis, 70);
  await expect(bidPanel(luis).locator('.price-xl')).toHaveText('$70');
  // The old price is still there, with the notice and without a way to bid on it.
  await expect(bidPanel(ana).locator('.price-xl')).toHaveText('$50');
  await expect(button).toBeDisabled();

  down = false;
  await ana.context().setOffline(false);
  const back = Date.now();
  await expect(bidPanel(ana).locator('.price-xl')).toHaveText('$70', { timeout: 10_000 });
  // The room only gives the button back after a reload that succeeded. Its notice "Conexión recuperada" is not
  // checked here: it shares its place with "Te superaron", and the last one of the two stays.
  await expect(button).toBeEnabled({ timeout: 10_000 });
  const seconds = (Date.now() - back) / 1000;
  testInfo.annotations.push({ type: 'recovery', description: `${seconds.toFixed(1)} s` });
  expect(seconds).toBeLessThan(10);
  await expect(bidPanel(ana).locator('.history li')).toHaveCount(3);
  await expect(bidPanel(ana).getByText('Te superaron con $70').filter({ visible: true }).first()).toBeVisible();

  await expect(button).toHaveText('Pujar $75');
  await button.click();
  await expect(bidPanel(luis).locator('.price-xl')).toHaveText('$75');
});

test('sign in, publish, bid, be outbid and win when the server closes the auction', async ({ browser, page: ana }, testInfo) => {
  test.setTimeout(240_000);
  const id = `${run}-${testInfo.project.name}`;
  const title = `Cámara de prueba ${id}`;
  const seller = await signUp(browser, 'Valeria Prueba', `valeria.${id}@example.test`);
  const luis = await signUp(browser, 'Luis Prueba', `luis.${id}@example.test`);
  await signUp(browser, 'Ana Prueba', `ana.${id}@example.test`);

  await ana.goto('/ingresar');
  await ana.getByLabel('Correo electrónico').fill(`ana.${id}@example.test`);
  await ana.getByLabel('Contraseña').fill(password);
  await ana.locator('form').getByRole('button', { name: /^Ingresar/ }).click();
  await expect(ana).toHaveURL(/\/subastas$/);

  // The API asks for at least one minute, and the field has no seconds.
  const closesAt = new Date(Math.ceil((Date.now() + 90_000) / 60_000) * 60_000);
  await publish(seller, title, closesAt);

  await ana.goto('/subastas');
  await ana.getByText(title).click();
  await expect(bidPanel(ana)).toBeVisible();
  await luis.goto(ana.url());
  await seller.goto(ana.url());
  await expect(seller.getByText('Es tu subasta')).toBeVisible();

  await bid(ana, 50);
  await expect(ana.getByText(/Eres el mejor postor/).first()).toBeVisible();

  // Nobody reloads from here on: every change arrives by WebSocket.
  await bid(luis, 60);
  await expect(ana.getByText(/Te superaron/).first()).toBeVisible();

  await expect(luis.getByText(/ganaste/i).first()).toBeVisible({ timeout: 180_000 });
  await expect(bidPanel(ana).getByLabel('Monto de tu puja en dólares')).toHaveCount(0);
  await expect(ana.getByText(/ganaste/i)).toHaveCount(0);
});
