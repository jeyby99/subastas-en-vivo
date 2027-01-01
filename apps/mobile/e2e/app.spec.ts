import { expect, test, type Page } from '@playwright/test';
import { airplane, darkMode, install, isInFront, keyboardIsOpen, open, pause, photo, place, pressBack, touch } from './phone';

// The checks of the Android app that were waiting for a phone: GPW-78, GPW-197, GPW-218, GPW-231 and GPW-232.
// SAMPLE_APK has the sample data of the web app. QA_API_APK reads the API of QA, and only reads.

const CAMERA = 'Cámara de rollo vintage';
const cards = (page: Page) => page.locator('a[href^="/subastas/"]');

test.describe('with the sample data', () => {
  test.beforeAll(() => install(process.env.SAMPLE_APK!));
  test.afterAll(() => darkMode(false));

  for (const dark of [false, true]) {
    test(`the QA strip, the version and the bars of the phone, ${dark ? 'dark' : 'light'}`, async () => {
      darkMode(dark);
      const page = await open();
      await expect(cards(page).first()).toBeVisible();
      photo(`list-${dark ? 'dark' : 'light'}`);

      const strip = await place(page, page.getByText('QA · Entorno de pruebas', { exact: true }));
      expect(strip.safeTop, 'the phone has a status bar').toBeGreaterThan(0);
      expect(strip.top, 'the strip is under the status bar').toBeGreaterThanOrEqual(strip.safeTop);

      const tabs = page.getByRole('navigation', { name: 'Navegación inferior' });
      const last = await place(page, tabs.getByRole('link').first());
      expect(last.bottom, 'the navigation is above the gesture bar').toBeLessThanOrEqual(last.safeBottom);

      const version = page.getByRole('contentinfo').getByText(process.env.APP_VERSION!);
      await version.scrollIntoViewIfNeeded();
      await expect(version).toBeInViewport();
      photo(`version-${dark ? 'dark' : 'light'}`);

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
    photo('room');

    const before = await page.evaluate(() => visualViewport!.height);
    await touch(page, amount);
    await expect.poll(keyboardIsOpen).toBe(true);
    await pause(1500);
    photo('room-keyboard');
    const visible = await page.evaluate(() => visualViewport!.height);
    expect(visible, 'the keyboard takes its space from the page').toBeLessThan(before - 150);
    for (const part of [amount, button]) {
      const box = (await part.boundingBox())!;
      expect(box.y).toBeGreaterThanOrEqual(0);
      expect(box.y + box.height).toBeLessThanOrEqual(visible + 0.5);
    }
  });
});

test.describe('with the API of QA', () => {
  test.beforeAll(() => install(process.env.QA_API_APK!));
  test.afterEach(() => airplane(false));

  test('the room says that there is no connection, and gets the price again', async () => {
    const page = await open();
    await cards(page).first().click();
    const panel = page.getByRole('complementary', { name: 'Panel de pujas' });
    await expect(panel).toBeVisible();
    await pause(3000);
    airplane(true);
    await expect(page.getByText(/Sin conexión/).first()).toBeVisible();
    photo('room-offline');
    airplane(false);
    await page.waitForFunction(() => navigator.onLine, undefined, { timeout: 60_000 });
    const start = Date.now();
    await expect(page.getByText('Conexión recuperada. El precio está actualizado.')).toBeVisible();
    const seconds = (Date.now() - start) / 1000;
    console.log(`Room back ${seconds.toFixed(1)} s after the network`);
    photo('room-back');
    expect(seconds).toBeLessThanOrEqual(10);
  });

  test('opened without a connection, the app shows the last list', async () => {
    const page = await open();
    await expect(cards(page).first()).toBeVisible();
    const total = await cards(page).count();
    await pause(3000);
    airplane(true);
    const offline = await open();
    await expect(offline.getByText(/Esta es la última lista que viste/)).toBeVisible();
    expect(await cards(offline).count()).toBe(total);
    photo('list-offline');
  });
});
