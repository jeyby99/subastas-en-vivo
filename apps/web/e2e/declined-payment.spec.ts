import AxeBuilder from '@axe-core/playwright';
import type { Locator, Page } from '@playwright/test';
import { expect, test } from './fixtures';

// GPW-206: a winner whose charge was declined, until the sale is completed or closed, with the sample data.

const WCAG = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'];
const CAMERA = '/subastas/auc-1';
const COFFEE = '/subastas/auc-4';
const BIKE = '/subastas/auc-3';

const panelOf = (page: Page): Locator => page.getByRole('complementary', { name: 'Panel de pujas' });

async function signIn(page: Page) {
  await page.goto('/ingresar');
  await page.getByRole('button', { name: 'Comprador' }).click();
  await page.getByRole('button', { name: 'Ingresar' }).click();
  await expect(page).toHaveURL(/\/subastas$/);
}

async function presenter(page: Page, button: string) {
  const controls = panelOf(page).locator('details');
  if ((await controls.getAttribute('open')) === null) await controls.locator('summary').click();
  await controls.getByRole('button', { name: button }).click();
}

async function win(page: Page, room: string) {
  await page.goto(room);
  await panelOf(page).getByRole('button', { name: /^Pujar/ }).click();
  await expect(panelOf(page).getByRole('status')).toContainText('Vas ganando');
  await presenter(page, 'Cerrar ahora');
  await expect(panelOf(page).getByRole('status')).toContainText('¡Ganaste!');
}

async function decline(page: Page, room: string) {
  await page.goto(room);
  await presenter(page, 'Simular pago rechazado');
  await expect(panelOf(page).getByRole('status')).toContainText('No pudimos cobrar');
}

test('a declined winner pays with another card and can bid again', { tag: '@mock-data' }, async ({ context, page }) => {
  await signIn(page);
  await win(page, CAMERA);
  await decline(page, CAMERA);
  await expect(panelOf(page).getByRole('status')).toContainText('No hay penalización');

  // Another window, in an auction that is still open.
  const other = await context.newPage();
  await other.goto(BIKE);
  await expect(panelOf(other)).toContainText('Todavía no puedes pujar: tu pago de $105 por «Cámara de rollo vintage» está pendiente.');
  await expect(other.getByLabel('Monto de tu puja en dólares')).toHaveCount(0);

  await panelOf(page).getByRole('link', { name: 'Cambiar tarjeta y pagar' }).click();
  await expect(page.getByRole('region', { name: 'Lo que se va a cobrar' })).toContainText('$105');
  await page.getByRole('button', { name: 'Simular tarjeta rechazada' }).click();
  await expect(page.getByText('Estamos intentando el cobro otra vez')).toBeVisible();
  await expect(page.getByText('La tarjeta nueva también fue rechazada')).toBeVisible();

  await page.getByRole('button', { name: 'Usar otra tarjeta' }).click();
  await page.getByRole('button', { name: 'Simular tarjeta aceptada' }).click();
  await expect(page.getByText('Pago confirmado')).toBeVisible();

  // Without reloading.
  await expect(other.getByLabel('Monto de tu puja en dólares')).toBeVisible();
});

test('two purchases: one card, one button and the result of each one', { tag: '@mock-data' }, async ({ page }) => {
  await signIn(page);
  await win(page, CAMERA);
  await win(page, COFFEE);
  await decline(page, CAMERA);
  await decline(page, COFFEE);

  await page.goto('/cuenta');
  await expect(page.getByText('No pudimos cobrar 2 compras')).toBeVisible();
  await page.getByRole('link', { name: 'Cambiar tarjeta y pagar $260' }).click();
  await expect(page.getByRole('region', { name: 'Lo que se va a cobrar' })).toContainText('Total');
  await page.getByRole('button', { name: 'Simular que solo paga la primera' }).click();
  await expect(page.getByText('Pago confirmado')).toBeVisible();
  await expect(page.getByText('No pudimos cobrar $155')).toBeVisible();
});

test('the time to pay ends: no sale, without the name of the winner', { tag: '@mock-data' }, async ({ browser, page }) => {
  await signIn(page);
  await win(page, CAMERA);
  await decline(page, CAMERA);
  await presenter(page, 'Terminar el plazo');
  await expect(panelOf(page).getByRole('status')).toContainText('Se acabó el tiempo para pagar');
  await expect(panelOf(page).getByRole('link', { name: 'Cambiar tarjeta y pagar' })).toHaveCount(0);

  // A visitor, with the same sample data and no session.
  const storage = await page.evaluate(() => Object.entries(localStorage).filter(([key]) => key !== 'live-auctions.token'));
  const visitor = await (await browser.newContext()).newPage();
  await visitor.addInitScript((entries) => entries.forEach(([key, value]) => localStorage.setItem(key, value)), storage);
  await visitor.goto(new URL(CAMERA, page.url()).href);
  const status = panelOf(visitor).getByRole('status');
  await expect(status).toHaveText('Cerró sin venta: el pago no se completó.');
  await expect(visitor.getByText('Sin venta', { exact: true })).toBeVisible();
  await visitor.context().close();
});

for (const width of [390, 768, 1280]) {
  for (const colorScheme of ['light', 'dark'] as const) {
    test(`every state passes WCAG 2.2 AA at ${width} px, ${colorScheme}`, { tag: '@mock-data' }, async ({ page, isMobile }) => {
      test.skip(isMobile, 'The size is set here');
      test.slow();
      await page.setViewportSize({ width, height: 844 });
      await page.emulateMedia({ colorScheme, reducedMotion: 'reduce' });
      const check = async (state: string) => {
        const { violations } = await new AxeBuilder({ page }).withTags(WCAG).options({ preload: false }).analyze();
        expect.soft(violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(' ')).join(', ')}`), state).toEqual([]);
        const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
        expect.soft(overflow, `${state}: horizontal scroll`).toBe(0);
      };
      await signIn(page);
      await win(page, CAMERA);
      await win(page, COFFEE);
      await decline(page, CAMERA);
      await check('declined room');
      await decline(page, COFFEE);
      await page.goto('/cuenta');
      await expect(page.locator('.rows a').first()).toBeVisible();
      await check('account');
      await page.goto(BIKE);
      await expect(panelOf(page)).toContainText('Todavía no puedes pujar');
      await check('blocked');
      await page.goto('/cuenta/tarjeta');
      await expect(page.getByText('Se cobrará ahora en esta tarjeta')).toBeVisible();
      await check('card');
      await page.getByRole('button', { name: 'Simular que solo paga la primera' }).focus();
      await page.keyboard.press('Enter');
      await expect(page.getByText('Estamos intentando el cobro otra vez').first()).toBeVisible();
      await check('charging');
      await expect(page.getByText('No pudimos cobrar $155')).toBeVisible();
      await check('results');
      await page.goto(COFFEE);
      await presenter(page, 'Terminar el plazo');
      await expect(panelOf(page).getByRole('status')).toContainText('Se acabó el tiempo');
      await check('no sale');
    });
  }
}
