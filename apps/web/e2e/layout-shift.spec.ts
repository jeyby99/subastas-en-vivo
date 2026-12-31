import { expect, test } from './fixtures';

// GPW-233: the footer has to wait below the screen until the auctions arrive. When it was on screen, it
// jumped down with them, and the layout shift was the main problem in PageSpeed Insights.
// '/' redirects to the auctions: the empty page before that also showed the footer.
for (const path of ['/', '/subastas', '/subastas/auc-1']) {
  test(`${path} does not move while it loads @mock-data`, async ({ page }) => {
    await page.addInitScript(() => {
      const scores: number[] = [];
      Object.assign(window, { __layoutShifts: scores });
      new PerformanceObserver((list) => {
        for (const entry of list.getEntries()) scores.push((entry as PerformanceEntry & { value: number }).value);
      }).observe({ type: 'layout-shift', buffered: true });
    });
    // As on a slow network: the code of the screen arrives after the frame.
    await page.route(/\/assets\/Auction(List|Room)-.*\.js$/, async (route) => {
      await new Promise((done) => setTimeout(done, 300));
      await route.continue();
    });
    await page.goto(path);
    await expect(page.locator('.card, .bid-panel').first()).toBeVisible();
    await page.evaluate(() => document.fonts.ready);
    // Two frames: the shift of the last change is reported after it is painted.
    await page.evaluate(() => new Promise((done) => requestAnimationFrame(() => requestAnimationFrame(done))));

    const total = await page.evaluate(() =>
      (window as unknown as { __layoutShifts: number[] }).__layoutShifts.reduce((sum, value) => sum + value, 0),
    );
    // PageSpeed calls 0.1 or less "good". The change of font moves the text about 0.002.
    expect(total).toBeLessThan(0.01);
  });
}
