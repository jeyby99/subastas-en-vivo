import type { Locator, Page } from '@playwright/test';
import { expect, test } from './fixtures';

// GPW-232: on a phone the price, the time and the bid form stay in sight above the navigation.
// The numbers of the criteria are those of docs/specs/GPW-232-mobile-app-look.md.

const CAMERA = 'Cámara de rollo vintage';
const PHONES = [360, 390, 430];

const panel = (page: Page) => page.getByRole('complementary', { name: 'Panel de pujas' });
const amount = (page: Page) => page.getByLabel('Monto de tu puja en dólares');
const bidButton = (page: Page) => panel(page).getByRole('button', { name: /^Pujar/ });

async function openRoom(page: Page, account?: 'Comprador' | 'Vendedora de la cámara', title = CAMERA) {
  if (account) {
    await page.goto('/ingresar');
    await page.getByRole('button', { name: account }).click();
    await page.getByRole('button', { name: 'Ingresar' }).click();
    await expect(page).toHaveURL(/\/subastas$/);
  } else {
    await page.goto('/subastas');
  }
  await page.getByText(title).click();
  await expect(page.getByRole('heading', { level: 1, name: title })).toBeVisible();
}

/** The text of every element at double size, like the text setting of a phone. */
const doubleText = (page: Page) =>
  page.evaluate(() => {
    const sizes = [...document.querySelectorAll<HTMLElement>('body *')].map((element) => ({
      element,
      size: Number.parseFloat(getComputedStyle(element).fontSize) * 2,
    }));
    for (const { element, size } of sizes) element.style.fontSize = `${size}px`;
  });

const scrollTo = (page: Page, end: 'top' | 'middle' | 'bottom') =>
  page.evaluate((to) => {
    const room = document.documentElement;
    const last = room.scrollHeight - room.clientHeight;
    window.scrollTo({ top: { top: 0, middle: last / 2, bottom: last }[to], behavior: 'instant' });
  }, end);

/** Visible controls that are smaller than 44 by 44 px. */
const smallTargets = (page: Page) =>
  page.evaluate(() =>
    [...document.querySelectorAll<HTMLElement>('a, button, input, summary')]
      .map((element) => ({ element, box: element.getBoundingClientRect() }))
      .filter(({ box }) => box.width > 0 && (box.width < 43.9 || box.height < 43.9))
      .map(({ element, box }) => `${element.outerHTML.slice(0, 70)} ${box.width.toFixed(1)}x${box.height.toFixed(1)}`),
  );

for (const width of PHONES) {
  test(`the bid stays in sight at ${width} px (criteria 1, 2 and 4)`, { tag: '@mock-data' }, async ({ page }) => {
    await page.setViewportSize({ width, height: 780 });
    await openRoom(page, 'Comprador');

    for (const end of ['top', 'middle', 'bottom'] as const) {
      await scrollTo(page, end);
      const tabs = (await page.getByRole('navigation', { name: 'Navegación inferior' }).boundingBox())!;
      const bar = (await page.locator('.bid-bar').boundingBox())!;
      expect(bar.y + bar.height, `the bar touches the navigation at the ${end}`).toBeCloseTo(tabs.y, 0);
      for (const part of [page.locator('.bid-bar .price-xl'), page.locator('.bid-bar .countdown'), amount(page), bidButton(page)]) {
        await expect(part).toBeInViewport({ ratio: 1 });
      }
    }

    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(width);
    expect(await smallTargets(page)).toEqual([]);
  });
}

test('the bar shows what applies to a visitor and to the seller (criterion 3)', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await openRoom(page);
  await expect(page.locator('.bid-bar').getByRole('link', { name: 'Ingresa para pujar' })).toBeInViewport({ ratio: 1 });
  await expect(bidButton(page)).toHaveCount(0);

  await openRoom(page, 'Vendedora de la cámara');
  await expect(page.locator('.bid-bar').getByText('Es tu subasta: no puedes pujar en ella.')).toBeInViewport({ ratio: 1 });
  await expect(bidButton(page)).toHaveCount(0);
});

test('the bar shows the result of a closed auction (criterion 3)', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await openRoom(page, 'Comprador');
  await amount(page).fill('150');
  await bidButton(page).click();
  await expect(panel(page).getByRole('status')).toContainText('Vas ganando');

  await page.getByText('Controles de demostración').click();
  await page.getByRole('button', { name: 'Cerrar ahora' }).click();

  const result = page.locator('.bid-bar').getByRole('status');
  await expect(result).toContainText('¡Ganaste! Pago pendiente de $150');
  await expect(result).toBeInViewport({ ratio: 1 });
  await expect(amount(page)).toHaveCount(0);
});

for (const { title, text } of [
  { title: 'Guitarra acústica', text: 'Cerró sin pujas: no hubo venta.' },
  { title: 'Bicicleta urbana', text: 'Ganó María S. con $240' },
]) {
  test(`the bar says "${text}" (criterion 11)`, { tag: '@mock-data' }, async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 780 });
    await openRoom(page, 'Comprador', title);
    await page.getByText('Controles de demostración').click();
    await page.getByRole('button', { name: 'Cerrar ahora' }).click();
    await scrollTo(page, 'bottom');

    const result = page.locator('.bid-bar').getByRole('status');
    await expect(result).toContainText(text);
    await expect(result).toBeInViewport({ ratio: 1 });
    await expect(bidButton(page)).toHaveCount(0);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(360);
  });
}

test('with the text at 200 % the navigation does not cover the bid (criterion 12)', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 780 });
  await openRoom(page, 'Comprador');
  await doubleText(page);

  const bottomOf = async (locator: Locator) => {
    const box = (await locator.boundingBox())!;
    return box.y + box.height;
  };
  const navigation = page.getByRole('navigation', { name: 'Navegación inferior' });
  await expect
    .poll(async () => Math.round((await navigation.boundingBox())!.y - (await bottomOf(page.locator('.bid-bar')))))
    .toBe(0);
  expect(await bottomOf(bidButton(page))).toBeLessThanOrEqual((await navigation.boundingBox())!.y);
  await expect(bidButton(page)).toBeInViewport({ ratio: 1 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(360);

  await bidButton(page).click();
  await expect(panel(page).getByRole('status')).toContainText('Vas ganando');
});

test('the way back from sign-in is the auction that asked for it', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await openRoom(page);
  const room = page.url();
  await page.getByRole('link', { name: 'Ingresa para pujar' }).click();
  await page.getByRole('link', { name: 'Crear una cuenta' }).click();
  await expect(page).toHaveURL(/crear-cuenta$/);
  await page.getByRole('link', { name: 'Volver' }).click();
  await expect(page).toHaveURL(/ingresar$/);
  await page.getByRole('link', { name: 'Volver' }).click();
  await expect(page).toHaveURL(room);

  await page.goto('/vender'); // needs a session, so it sends the visitor to sign in
  await expect(page).toHaveURL(/ingresar$/);
  await page.getByRole('link', { name: 'Volver' }).click();
  await expect(page).toHaveURL(/\/subastas$/);
});

test('a lost connection is explained inside the bar (criterion 10)', { tag: '@mock-data' }, async ({ page, context }) => {
  await page.setViewportSize({ width: 360, height: 780 });
  await openRoom(page, 'Comprador');
  await scrollTo(page, 'bottom');
  await context.setOffline(true);

  const notice = page.getByRole('alert').filter({ hasText: 'Sin conexión' });
  await expect(notice).toHaveCount(1);
  await expect(page.locator('.bid-bar').getByRole('alert')).toBeInViewport({ ratio: 1 });
  await expect(bidButton(page)).toBeInViewport({ ratio: 1 });
  await expect(bidButton(page)).toBeDisabled();

  await page.setViewportSize({ width: 834, height: 1194 });
  await expect(notice).toHaveCount(1); // the notice of GPW-78, at the top of the page

  await context.setOffline(false);
  await expect(notice).toHaveCount(0);
  await expect(bidButton(page)).toBeEnabled();
});

test('the amount, the button and the error fit above the keyboard (criterion 5)', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 780 });
  await openRoom(page, 'Comprador');
  await amount(page).click();
  await page.setViewportSize({ width: 360, height: 420 }); // what is left when the keyboard opens
  await amount(page).fill('50');
  await page.keyboard.press('Enter');

  const error = panel(page).getByText(/La puja mínima es/);
  for (const part of [amount(page), bidButton(page), error]) {
    await expect(part).toBeInViewport({ ratio: 1 });
  }
});

test('no focused control is hidden by the header or the bar (criterion 12)', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 780 });
  await openRoom(page, 'Comprador');
  await page.getByText('Controles de demostración').click();
  await page.reload();
  await expect(amount(page)).toBeVisible();
  await page.getByText('Controles de demostración').click();
  await scrollTo(page, 'top');

  const hidden: string[] = [];
  const visited = new Set<string>();
  for (let presses = 0; presses < 30; presses++) {
    await page.keyboard.press('Shift+Tab');
    const focused = await page.evaluate(() => {
      const element = document.activeElement as HTMLElement;
      if (element === document.body) return null;
      const box = element.getBoundingClientRect();
      const top = document.elementFromPoint(box.x + box.width / 2, box.y + box.height / 2);
      return { name: element.outerHTML.slice(0, 80), seen: !!top && (element.contains(top) || top.contains(element)) };
    });
    if (!focused) continue;
    visited.add(focused.name);
    if (!focused.seen) hidden.push(focused.name);
  }
  expect(visited.size).toBeGreaterThan(6);
  expect(hidden).toEqual([]);
});

test('the back button of the room returns to the list', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await openRoom(page);
  await expect(page.getByRole('banner')).toBeHidden(); // the room has its own header
  await page.getByRole('link', { name: 'Todas las subastas' }).click();
  await expect(page).toHaveURL(/\/subastas$/);
  await expect(page.getByRole('banner')).toBeVisible();
});

test('from tablet up the bid panel is a card beside the photo (criterion 8)', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 834, height: 1194 });
  await openRoom(page, 'Comprador');
  await expect(page.getByRole('banner')).toBeVisible();
  const photo = (await page.locator('.room-media').boundingBox())!;
  const card = (await panel(page).boundingBox())!;
  expect(card.x).toBeGreaterThan(photo.x + photo.width);
  expect(card.y).toBeCloseTo(photo.y, 0);
});
