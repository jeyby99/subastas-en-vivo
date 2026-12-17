import { expect, test } from './fixtures';

// GPW-134: when an auction closes, every open screen shows the result without reloading.
// Two pages of the same browser share the mock API (localStorage + BroadcastChannel), like two
// windows connected to the server over STOMP.

test('two open rooms show the winner, then the payment, without reloading', { tag: '@mock-data' }, async ({ context, page }) => {
  await page.goto('/ingresar');
  await page.getByRole('button', { name: 'Comprador' }).click();
  await page.getByRole('button', { name: 'Ingresar' }).click();
  await expect(page).toHaveURL(/\/subastas$/);

  await page.getByText('Cámara de rollo vintage').click();
  const panel = page.getByRole('complementary', { name: 'Panel de pujas' });
  await panel.getByLabel('Monto de tu puja en dólares').fill('150');
  await panel.getByRole('button', { name: /^Pujar/ }).click();
  await expect(panel.getByRole('status')).toContainText('Vas ganando');

  const other = await context.newPage();
  await other.goto(page.url());
  const otherPanel = other.getByRole('complementary', { name: 'Panel de pujas' });
  await expect(otherPanel.getByLabel('Monto de tu puja en dólares')).toBeVisible();

  await panel.getByText('Controles de demostración').click();
  await panel.getByRole('button', { name: 'Cerrar ahora' }).click();

  for (const room of [panel, otherPanel]) {
    await expect(room.getByRole('status')).toContainText('¡Ganaste! Pago pendiente de $150', { timeout: 3000 });
    await expect(room.getByLabel('Monto de tu puja en dólares')).toHaveCount(0);
  }

  await panel.getByText('Controles de demostración').click();
  await panel.getByRole('button', { name: 'Simular pago aprobado' }).click();
  for (const room of [panel, otherPanel]) {
    await expect(room.getByRole('status')).toContainText('Pago confirmado. ¡Es tuyo!', { timeout: 3000 });
  }
  await expect(other.getByText('Vendida', { exact: true })).toBeVisible();
});
