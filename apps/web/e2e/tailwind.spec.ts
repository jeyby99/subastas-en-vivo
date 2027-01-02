import { expect, test } from './fixtures';

// GPW-160: a Tailwind class takes the value of our design token, in both themes. The element is the
// empty message of the auction list, shown here by a search that finds nothing.

const tokens = {
  light: { ink: 'rgb(16, 24, 40)', surface: 'rgb(255, 255, 255)' },
  dark: { ink: 'rgb(245, 247, 251)', surface: 'rgb(22, 34, 74)' },
};

for (const colorScheme of ['light', 'dark'] as const) {
  test(`Tailwind classes follow the design tokens in the ${colorScheme} theme @mock-data`, async ({ page }) => {
    await page.emulateMedia({ colorScheme });
    await page.setViewportSize({ width: 1280, height: 800 });
    await page.goto('/subastas?q=nothing-matches-this');
    const message = page.getByText('No hay subastas que coincidan con tu búsqueda.');

    await expect(message).toHaveCSS('color', tokens[colorScheme].ink); // text-ink
    await expect(message).toHaveCSS('background-color', tokens[colorScheme].surface); // bg-surface
    await expect(message).toHaveCSS('padding-left', '16px'); // px-4, from the tablet size up

    // The same values could come from somewhere else, so change the tokens: the classes must follow.
    await message.evaluate((element) => {
      element.style.setProperty('--color-text-primary', 'rgb(1, 2, 3)');
      element.style.setProperty('--color-bg-surface', 'rgb(4, 5, 6)');
      element.style.setProperty('--space-4', '20px');
    });
    await expect(message).toHaveCSS('color', 'rgb(1, 2, 3)');
    await expect(message).toHaveCSS('background-color', 'rgb(4, 5, 6)');
    await expect(message).toHaveCSS('padding-left', '20px');

    // On a phone the message keeps its full width, as before Tailwind.
    await page.setViewportSize({ width: 360, height: 800 });
    await expect(message).toHaveCSS('padding-left', '0px');
  });
}
