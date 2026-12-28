import AxeBuilder from '@axe-core/playwright';
import { expect, test } from './fixtures';

// GPW-218: only a QA build says that it is QA. The version of the footer tells which build is running, so
// the same test checks both cases. /como-funciona makes no API call: this also runs on the image of the real API.
const strip = 'QA · Entorno de pruebas';

for (const width of [360, 768, 1280]) {
  for (const colorScheme of ['light', 'dark'] as const) {
    test(`QA says that it is QA, and PROD does not, at ${width} px in ${colorScheme} mode`, async ({ page }) => {
      await page.emulateMedia({ colorScheme });
      await page.setViewportSize({ width, height: 780 });
      await page.goto('/como-funciona');
      await expect(page.locator('main h1')).toBeVisible();
      const version = await page.getByRole('contentinfo').textContent();
      const bar = page.getByText(strip, { exact: true });

      if (!/-qa\.\d+$/.test(version ?? '')) {
        await expect(bar).toHaveCount(0);
        await expect(page).toHaveTitle('Subastas en vivo');
        return;
      }
      await expect(page).toHaveTitle('[QA] Subastas en vivo');
      await expect(bar).toBeInViewport({ ratio: 1 });
      const above = (await bar.boundingBox())!;
      const header = (await page.getByRole('banner').boundingBox())!;
      expect(header.y, 'the strip does not cover the header').toBeGreaterThanOrEqual(above.y + above.height - 0.5);
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(width);
      const { violations } = await new AxeBuilder({ page }).include('.qa-bar').analyze();
      expect(violations).toEqual([]);

      // It leaves with the scroll, and a new screen starts at the top again.
      await page.setViewportSize({ width, height: 400 }); // this page is short on a computer
      await page.evaluate(() => window.scrollTo({ top: document.documentElement.scrollHeight, behavior: 'instant' }));
      await expect(bar).not.toBeInViewport();
      await page.getByRole('link', { name: 'Subastas', exact: true }).filter({ visible: true }).click();
      await expect(page).toHaveURL(/\/subastas$/);
      await expect(bar).toBeInViewport({ ratio: 1 });
    });
  }
}
