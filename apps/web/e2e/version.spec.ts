import { expect, test } from './fixtures';

// GPW-197: anyone can see which release is running, without signing in. The page makes no API call,
// so this also runs on the images built for the real API.
test('the footer shows the version and the bottom navigation bar does not cover it', async ({ page }) => {
  await page.goto('/como-funciona');
  await expect(page.locator('main h1')).toBeVisible();

  const footer = page.getByRole('contentinfo');
  await expect(footer).toHaveText(/^Versión (de desarrollo|\d+\.\d+\.\d+(-(qa|dev)\.\d+)?)$/);

  await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight));
  const gap = await footer.evaluate((element) => {
    const text = document.createRange();
    text.selectNodeContents(element);
    // Hidden from tablet up: its top is 0 there, so compare with the bottom of the window instead.
    const bar = document.querySelector('.tabbar')!.getBoundingClientRect();
    return (bar.height > 0 ? bar.top : window.innerHeight) - text.getBoundingClientRect().bottom;
  });
  expect(gap).toBeGreaterThanOrEqual(0);
});
