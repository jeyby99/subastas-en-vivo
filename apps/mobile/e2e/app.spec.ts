import { expect, test, type Page } from '@playwright/test';
import { airplane, darkMode, install, isInFront, keyboardIsOpen, open, pause, photo, place, pressBack, touch } from './phone';

// The checks of the Android app that were waiting for a phone: GPW-78, GPW-197, GPW-218, GPW-231 and GPW-232.
// The app has the sample data of the web app: no environment is read or changed.

const CAMERA = 'Cámara de rollo vintage';
const cards = (page: Page) => page.locator('a[href^="/subastas/"]');

test.beforeAll(() => install(process.env.APK!));
test.afterEach(() => {
  airplane(false);
  darkMode(false);
});

for (const dark of [false, true]) {
  test(`the QA strip, the version and the bars of the phone, ${dark ? 'dark' : 'light'}`, async () => {
    darkMode(dark);
    const page = await open();
    await expect(cards(page).first()).toBeVisible();

    const scheme = await page.evaluate(() => getComputedStyle(document.documentElement).colorScheme);
    expect(scheme, 'the app follows the theme of the phone').toBe(dark ? 'dark' : 'light');

    const strip = await place(page, page.getByText('QA · Entorno de pruebas', { exact: true }));
    expect(strip.safeTop, 'the phone has a status bar').toBeGreaterThan(0);
    expect(strip.top, 'the strip is under the status bar').toBeGreaterThanOrEqual(strip.safeTop);

    const tabs = page.getByRole('navigation', { name: 'Navegación inferior' });
    const last = await place(page, tabs.getByRole('link').first());
    expect(last.bottom, 'the navigation is above the gesture bar').toBeLessThanOrEqual(last.safeBottom);

    await photo(`list-${dark ? 'dark' : 'light'}`);

    const version = page.getByRole('contentinfo').getByText(process.env.APP_VERSION!);
    await version.scrollIntoViewIfNeeded();
    await expect(version).toBeInViewport();
    await photo(`version-${dark ? 'dark' : 'light'}`);

    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth), 'no sideways scroll').toBeLessThanOrEqual(0);
  });
}

test('the back button returns to the list, and leaves the app only from there', async () => {
  const page = await open();
  await touch(page, cards(page).first());
  await expect(page.getByRole('complementary', { name: 'Panel de pujas' })).toBeVisible();
  pressBack();
  await pause(1500);
  expect(isInFront(), 'the app is still open').toBe(true);
  await expect(page).toHaveURL(/\/subastas$/);
  await expect(cards(page).first()).toBeVisible();
  pressBack();
  await expect.poll(isInFront).toBe(false);
});

test('with the keyboard open, the amount and the bid button are in sight', async () => {
  const page = await open();
  await page.getByRole('navigation', { name: 'Navegación inferior' }).getByRole('link', { name: 'Cuenta' }).click();
  await page.getByRole('button', { name: 'Comprador' }).click();
  await page.getByRole('button', { name: 'Ingresar' }).click();
  await page.getByText(CAMERA).click();
  const amount = page.getByLabel('Monto de tu puja en dólares');
  const button = page.getByRole('complementary', { name: 'Panel de pujas' }).getByRole('button', { name: /^Pujar/ });
  await expect(amount).toBeVisible();
  await photo('room');

  const before = await page.evaluate(() => visualViewport!.height);
  await touch(page, amount);
  await expect.poll(keyboardIsOpen).toBe(true);
  await pause(1500);
  await photo('room-keyboard');
  const visible = await page.evaluate(() => visualViewport!.height);
  expect(visible, 'the keyboard takes its space from the page').toBeLessThan(before - 150);
  for (const part of [amount, button]) {
    const box = (await part.boundingBox())!;
    expect(box.y).toBeGreaterThanOrEqual(0);
    expect(box.y + box.height).toBeLessThanOrEqual(visible + 0.5);
  }
});

test('the room says that there is no connection, and gets the price again', async () => {
  const page = await open();
  await cards(page).first().click();
  const panel = page.getByRole('complementary', { name: 'Panel de pujas' });
  await expect(panel).toBeVisible();
  await pause(3000);
  airplane(true);
  await expect(page.getByText(/Sin conexión/).filter({ visible: true }).first()).toBeVisible();
  await photo('room-offline');
  airplane(false);
  await page.waitForFunction(() => navigator.onLine, undefined, { timeout: 60_000 });
  const start = Date.now();
  await expect(page.getByText(/Conexión recuperada/).filter({ visible: true }).first()).toBeVisible();
  const seconds = (Date.now() - start) / 1000;
  console.log(`Room back ${seconds.toFixed(1)} s after the network`);
  await photo('room-back');
  expect(seconds).toBeLessThanOrEqual(10);
});

// The sample data answers without a network, so this one uses the app that calls an API. The address does not
// exist: the test answers the first time, and the second time the call fails like on a phone without signal.
test('opened without a connection, the app shows the last list', async () => {
  install(process.env.API_APK!);
  const page = await open();
  const item = { description: '', category: 'CAMERAS', imageUrl: null, startingPrice: 100, minimumRaise: 5, bidCount: 3, watchers: 0 };
  const time = { status: 'OPEN', closesAt: new Date(Date.now() + 86_400_000).toISOString(), createdAt: new Date().toISOString() };
  await page.route('**/api/auctions', (route) =>
    route.fulfill({
      headers: { 'Access-Control-Allow-Origin': '*' },
      json: [{ id: 'a1', title: CAMERA, currentPrice: 150, version: 1, sellerName: 'Ana', sellerCity: 'Quito', ...item, ...time }],
    }),
  );
  await page.reload();
  await expect(cards(page)).toContainText('$150');
  await pause(8000); // Android takes some seconds to write what the page stores
  airplane(true);
  const offline = await open();
  await expect(offline.getByText('Esta es la última lista que viste.')).toBeVisible();
  await expect(offline.getByText('Sin conexión.')).toBeVisible();
  await expect(cards(offline)).toContainText('$150');
  await photo('list-offline');
});
