import AxeBuilder from '@axe-core/playwright';
import type { Page } from '@playwright/test';
import { expect, test } from './fixtures';

// GPW-143: WCAG 2.2 AA on the main screens, in both themes, plus how the theme is chosen.
// The themes are reached the way a visitor reaches them: through the system color scheme.

const WCAG = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'];
const DARK_PAGE = 'rgb(11, 21, 48)';
const LIGHT_PAGE = 'rgb(245, 247, 251)';

async function signIn(page: Page, account: 'Comprador' | 'Vendedora de la cámara') {
  await page.goto('/ingresar');
  await page.getByRole('button', { name: account }).click();
  await page.getByRole('button', { name: 'Ingresar' }).click();
  // Signing in redirects to the auction list; wait for it before going on.
  await expect(page).toHaveURL(/\/subastas$/);
}

const screens: Record<string, (page: Page) => Promise<void>> = {
  'sign-in': async (page) => {
    await page.goto('/ingresar');
    await expect(page.getByRole('button', { name: 'Comprador' })).toBeVisible();
  },
  'auction list': async (page) => {
    await page.goto('/subastas');
    await expect(page.getByText('Cámara de rollo vintage')).toBeVisible(); // the cards, not the loading text
  },
  'auction room': async (page) => {
    await signIn(page, 'Comprador');
    await page.goto('/subastas');
    await page.getByText('Cámara de rollo vintage').click();
    await expect(page.getByRole('complementary', { name: 'Panel de pujas' })).toBeVisible();
  },
  publish: async (page) => {
    await signIn(page, 'Vendedora de la cámara');
    await page.goto('/vender');
    await expect(page.locator('main h1')).toBeVisible();
  },
  'sign-up with errors': async (page) => {
    await page.goto('/crear-cuenta');
    await page.getByRole('button', { name: 'Crear cuenta' }).click();
    await expect(page.getByText('Ingresa tu nombre.')).toBeVisible();
  },
  card: async (page) => {
    await signIn(page, 'Comprador');
    await page.goto('/cuenta');
    await page.getByRole('link', { name: 'Cambiar tarjeta' }).click();
    await expect(page.getByText('El prototipo no registra tarjetas')).toBeVisible();
  },
  account: async (page) => {
    await signIn(page, 'Vendedora de la cámara');
    await page.goto('/cuenta');
    await expect(page.getByRole('heading', { name: 'Mis subastas' })).toBeVisible();
    await expect(page.locator('.rows a').first()).toBeVisible();
  },
};

const pageBackground = (page: Page) => page.evaluate(() => getComputedStyle(document.body).backgroundColor);

for (const colorScheme of ['light', 'dark'] as const) {
  for (const [name, open] of Object.entries(screens)) {
    test(`the ${name} screen passes WCAG 2.2 AA in the ${colorScheme} theme`, { tag: '@mock-data' }, async ({ page }) => {
      await page.emulateMedia({ colorScheme, reducedMotion: 'reduce' });
      await open(page);

      // preload: false keeps axe from fetching the style sheets again.
      const { violations } = await new AxeBuilder({ page }).withTags(WCAG).options({ preload: false }).analyze();

      const found = violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(' ')).join(', ')}`);
      expect(found).toEqual([]);
    });
  }
}

test('the first visit follows the system theme', { tag: '@mock-data' }, async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'dark' });
  await page.goto('/subastas');
  expect(await pageBackground(page)).toBe(DARK_PAGE);
  await expect(page.locator('html')).not.toHaveAttribute('data-theme');
});

test('a chosen theme beats the system theme after a reload', { tag: '@mock-data' }, async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'light' });
  await page.goto('/subastas');
  await page.getByRole('button', { name: 'Activar modo oscuro' }).click();
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');

  await page.reload();

  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
  expect(await pageBackground(page)).toBe(DARK_PAGE);
  await expect(page.getByRole('button', { name: 'Activar modo claro' })).toBeVisible();
});

test('the page follows a system change while nothing was chosen', { tag: '@mock-data' }, async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'light' });
  await page.goto('/subastas');
  expect(await pageBackground(page)).toBe(LIGHT_PAGE);

  await page.emulateMedia({ colorScheme: 'dark' });

  await expect.poll(() => pageBackground(page)).toBe(DARK_PAGE);
  await expect(page.getByRole('button', { name: 'Activar modo claro' })).toBeVisible();
});

test('the auction room works with the keyboard only', { tag: '@mock-data' }, async ({ page }) => {
  await signIn(page, 'Comprador');
  await page.getByText('Cámara de rollo vintage').click();
  await expect(page.getByRole('complementary', { name: 'Panel de pujas' })).toBeVisible();
  await page.reload(); // start from the top of the page, as a keyboard user arriving on it
  await expect(page.locator('#bid-amount')).toBeVisible();

  const unfocusedOutlines: string[] = [];
  for (let presses = 0; presses < 40; presses++) {
    await page.keyboard.press('Tab');
    const focused = await page.evaluate(() => {
      const element = document.activeElement as HTMLElement;
      return { id: element.id, name: element.outerHTML.slice(0, 60), outline: getComputedStyle(element).outlineStyle, body: element === document.body };
    });
    if (!focused.body && focused.outline === 'none') unfocusedOutlines.push(focused.name);
    if (focused.id === 'bid-amount') break;
  }
  expect(unfocusedOutlines, 'every focused control shows an outline').toEqual([]);
  await expect(page.locator('#bid-amount')).toBeFocused();

  await page.keyboard.type('150');
  await page.keyboard.press('Enter');

  await expect(page.getByRole('complementary', { name: 'Panel de pujas' }).getByRole('status')).toContainText('Vas ganando');
});
