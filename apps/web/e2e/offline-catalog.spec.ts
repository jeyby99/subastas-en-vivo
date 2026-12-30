import { expect, test } from './fixtures';

// GPW-231, criteria 7 and 8: the last catalogue stays on screen without a connection, and what is
// stored of it has no data of any person, also after visiting a room signed in.
test('the catalogue is marked as old without a connection and stores no personal data', { tag: '@mock-data' }, async ({ page, context }) => {
  await page.goto('/ingresar');
  await page.getByRole('button', { name: 'Comprador' }).click();
  await page.getByRole('button', { name: 'Ingresar' }).click();
  await expect(page).toHaveURL(/\/subastas$/);

  await page.getByText('Cámara de rollo vintage').click();
  const panel = page.getByRole('complementary', { name: 'Panel de pujas' });
  await panel.getByLabel('Monto de tu puja en dólares').fill('150');
  await panel.getByRole('button', { name: /^Pujar/ }).click();
  await expect(panel.locator('.bid-pending')).toContainText('Enviando');
  await expect(panel.locator('.bid-pending')).toHaveCount(0);
  await expect(panel.locator('.history li.mine strong')).toHaveText(['$150']);

  const copy = () => page.evaluate(() => localStorage.getItem('live-auctions.catalog') ?? '');
  await expect.poll(copy).toContain('Cámara de rollo vintage');
  const { clientState } = JSON.parse(await copy());
  expect(clientState.queries.map((query: { queryKey: string[] }) => query.queryKey)).toEqual([['auctions']]);
  expect(clientState.mutations).toEqual([]);
  expect(await copy()).not.toMatch(/sellerId|sellerName|leaderId|winner|bidderName|token|@/);

  // A copy stored a moment ago is not taken as up to date when the app opens again.
  await page.goto('/subastas');
  await expect(page.getByRole('link', { name: /Cámara de rollo vintage/ })).toContainText('$150');
  await context.setOffline(true);
  await expect(page.getByText('Sin conexión.')).toBeVisible();
  await expect(page.getByText('Cámara de rollo vintage')).toBeVisible();
  await context.setOffline(false);
  await expect(page.getByText('Sin conexión.')).toHaveCount(0);
});
