import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

// GPW-160: the three forms in a real browser, where the colours are real: WCAG 2.2 AA with the errors on
// screen, in both themes, and the policy of the app blocking nothing.
const WCAG = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'];

for (const colorScheme of ['light', 'dark'] as const) {
  for (const name of ['Formik + Yup with Tailwind', 'Chakra UI', 'MUI']) {
    test(`${name} passes WCAG 2.2 AA with its errors in the ${colorScheme} theme`, async ({ page }) => {
      await page.emulateMedia({ colorScheme, reducedMotion: 'reduce' });
      const blocked: string[] = [];
      page.on('console', (message) => message.text().includes('Content Security Policy') && blocked.push(message.text().slice(0, 120)));
      await page.goto('/');
      const version = page.getByRole('region', { name, exact: true });
      await version.getByRole('button', { name: 'Crear cuenta' }).click();
      await expect(version.getByText('Ingresa tu nombre.')).toBeVisible();

      const { violations } = await new AxeBuilder({ page }).include(`section[aria-label="${name}"]`).withTags(WCAG).analyze();

      expect(violations.map((v) => `${v.id}: ${v.nodes.map((n) => `${n.target.join(' ')} ${n.failureSummary}`).join('; ')}`)).toEqual([]);
      expect(blocked).toEqual([]);
    });
  }
}
