import type { Page } from '@playwright/test';
import { expect, test } from './fixtures';

// GPW-232: the list, publish, sign-in, sign-up and account screens on a phone.
// The numbers of the criteria are those of docs/specs/GPW-232-mobile-app-look.md.

const PHONES = [360, 390, 430];
const tabs = (page: Page) => page.getByRole('navigation', { name: 'Navegación inferior' });
const publish = (page: Page) => page.getByRole('button', { name: 'Publicar artículo' });

async function signIn(page: Page) {
  await page.goto('/ingresar');
  await page.getByRole('button', { name: 'Comprador' }).click();
  await page.getByRole('button', { name: 'Ingresar' }).click();
  await expect(page).toHaveURL(/\/subastas$/);
}

async function publishItem(page: Page, title: string) {
  await page.goto('/vender');
  await page.getByLabel('Título').fill(title);
  await publish(page).click();
  await expect(page.getByRole('heading', { name: '¡Tu subasta está en vivo!' })).toBeVisible();
}

/** Visible controls smaller than 44 by 44 px. A checkbox or a file is measured by its label, which can be tapped too. */
const smallTargets = (page: Page) =>
  page.evaluate(() =>
    [...document.querySelectorAll<HTMLElement>('a, button, input, select, textarea, summary')]
      .map((element) => (element.matches('[type=checkbox], [type=file]') ? element.closest('label')! : element))
      .map((element) => ({ element, box: element.getBoundingClientRect() }))
      .filter(({ box }) => box.width > 0 && (box.width < 43.9 || box.height < 43.9))
      .map(({ element, box }) => `${element.outerHTML.slice(0, 70)} ${box.width.toFixed(1)}x${box.height.toFixed(1)}`),
  );

for (const width of PHONES) {
  test(`every screen fits and can be tapped at ${width} px (criteria 1 and 4)`, { tag: '@mock-data' }, async ({ page }) => {
    await page.setViewportSize({ width, height: 780 });
    const check = async (screen: string) => {
      expect(await page.evaluate(() => document.documentElement.scrollWidth), `${screen} does not scroll sideways`).toBe(width);
      expect(await smallTargets(page), `${screen} has targets of 44 px`).toEqual([]);
    };

    await page.goto('/ingresar');
    await expect(page.getByRole('heading', { name: 'Bienvenido de nuevo' })).toBeVisible();
    await check('sign-in');
    await page.goto('/crear-cuenta');
    await page.getByRole('button', { name: 'Crear cuenta' }).click();
    await expect(page.getByText('Ingresa tu nombre.')).toBeVisible();
    await check('sign-up with errors');

    await signIn(page);
    await check('list');
    await page.goto('/subastas?q=patineta');
    await page.getByRole('button', { name: 'Buscar' }).click();
    await expect(page.getByRole('link', { name: 'Ver todas las subastas' })).toBeVisible();
    await check('list without results');
    await page.goto('/cuenta');
    await expect(page.getByRole('main').getByRole('link', { name: 'Vender un artículo' })).toBeVisible();
    await check('new account');
    await page.goto('/vender');
    await publish(page).click();
    await expect(page.getByText('Escribe un título.')).toBeVisible();
    await check('publish with errors');
    await publishItem(page, 'Guitarra acústica con estuche rígido y un nombre muy largo');
    await check('published');
    await page.goto('/cuenta');
    await expect(page.getByText('Guitarra acústica')).toBeVisible();
    await check('account');
  });
}

test('the publish button stays above the navigation and says what is wrong', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 780 });
  await signIn(page);
  await page.goto('/vender');
  await expect(publish(page)).toBeInViewport({ ratio: 1 });
  const bar = (await page.locator('.form-actions').boundingBox())!;
  expect(bar.y + bar.height).toBeCloseTo((await tabs(page).boundingBox())!.y, 0);

  await page.getByLabel('Precio inicial (USD)').fill('0');
  await publish(page).click();
  await expect(page.getByRole('alert')).toHaveText('Revisa 2 campos antes de publicar.');
  await expect(page.getByLabel('Título')).toBeFocused();
  await expect(page.getByLabel('Título')).toBeInViewport({ ratio: 1 });

  await page.evaluate(() => window.scrollTo({ top: document.documentElement.scrollHeight, behavior: 'instant' }));
  await expect(page.getByText('El precio no puede cambiar después de la primera puja.').first()).toBeInViewport({ ratio: 1 });
  await expect(publish(page)).toBeInViewport({ ratio: 1 });
});

test('no focused field of a form is hidden by the header or a bar (criterion 12)', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 780 });
  await signIn(page);
  for (const path of ['/vender', '/crear-cuenta']) {
    await page.goto(path);
    await expect(page.locator('main form')).toBeVisible();
    for (const key of ['Tab', 'Shift+Tab']) {
      const hidden: string[] = [];
      let fields = 0;
      for (let presses = 0; presses < 32; presses++) {
        await page.keyboard.press(key);
        const focused = await page.evaluate(() => {
          const element = document.activeElement as HTMLElement;
          if (!element.closest('main form') || element.matches('[type=file]')) return null;
          const box = element.getBoundingClientRect();
          const top = document.elementFromPoint(box.x + box.width / 2, box.y + box.height / 2);
          return { name: element.outerHTML.slice(0, 80), seen: !!top && (element.contains(top) || top.contains(element)) };
        });
        if (!focused) continue;
        fields++;
        if (!focused.seen) hidden.push(focused.name);
      }
      expect(fields).toBeGreaterThan(5);
      expect(hidden, `${path} with ${key}`).toEqual([]);
    }
  }
});

test('with the keyboard open the field and its label are in sight', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 420 }); // what is left when the keyboard opens
  await page.goto('/ingresar');
  await page.getByLabel('Contraseña').click();
  await expect(page.getByLabel('Contraseña')).toBeInViewport({ ratio: 1 });
  await expect(tabs(page)).toBeHidden();
});

test('the header has the title and the way back of each screen', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  const header = page.getByRole('banner');
  await page.goto('/crear-cuenta');
  await expect(header.getByText('Crear cuenta')).toBeVisible();
  await expect(header.getByRole('link', { name: 'Subastas en vivo' })).toBeHidden();
  await expect(tabs(page).getByRole('link', { name: 'Cuenta' })).toHaveAttribute('aria-current', 'page');
  await header.getByRole('link', { name: 'Volver' }).click();
  await expect(page).toHaveURL(/\/ingresar$/);
  await expect(tabs(page).getByRole('link', { name: 'Cuenta' })).toHaveAttribute('aria-current', 'page');
  await header.getByRole('link', { name: 'Volver' }).click();
  await expect(page).toHaveURL(/\/subastas$/);
  await expect(header.getByRole('link', { name: 'Subastas en vivo' })).toBeVisible();
});

test('the account shows each bid with its status', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await signIn(page);
  await page.getByText('Cámara de rollo vintage').click();
  await page.getByLabel('Monto de tu puja en dólares').fill('150');
  await page.getByRole('button', { name: /^Pujar/ }).click();
  await expect(page.locator('.bid-bar').getByRole('status')).toContainText('Vas ganando');
  await page.goto('/cuenta');
  const row = page.getByRole('link', { name: /Cámara de rollo vintage/ });
  await expect(row.locator('.row-detail')).toHaveText('$150');
  await expect(row.locator('.row-status')).toHaveText('Vas ganando');
  await expect(row.locator('.row-status')).toBeVisible();
});

test('from tablet up nothing of the phone layout appears (criterion 8)', { tag: '@mock-data' }, async ({ page }) => {
  await page.setViewportSize({ width: 834, height: 1194 });
  await signIn(page);
  for (const path of ['/subastas?q=patineta', '/vender', '/cuenta']) {
    await page.goto(path);
    await expect(page.getByRole('main')).toBeVisible();
    expect(await page.locator('.phone-only').evaluateAll((all) => all.filter((one) => one.getClientRects().length > 0).length)).toBe(0);
  }
  await page.goto('/vender');
  await expect(page.getByRole('complementary', { name: 'Vista previa para compradores' })).toBeVisible();
});
