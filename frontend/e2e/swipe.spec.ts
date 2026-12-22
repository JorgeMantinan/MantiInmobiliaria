import { expect, test } from '@playwright/test';
import { alertasDeApp, registrar } from './ayudas/cuentas';

/** Tarjeta del deck: `<article>` de `CartaSwipe` con enlace a la ficha. */
const CARTA = 'article:has(a[href^="/inmuebles/"])';

/**
 * Modo swipe autenticado: deck real del seed (35 inmuebles activos), una
 * decisión y su feedback. El usuario es nuevo en cada ejecución, así que su
 * deck empieza siempre completo — nada de datos frágiles ni de swipes previos.
 */
test('un usuario registrado realiza un swipe y el deck avanza', async ({ page }) => {
  await registrar(page);

  // Se escucha ANTES del clic: el POST de la decisión (201 en la primera).
  const decision = page.waitForResponse(
    (respuesta) =>
      respuesta.url().includes('/api/v1/swipes') &&
      respuesta.request().method() === 'POST' &&
      respuesta.status() < 400,
  );

  await page.goto('/swipe');

  // Deck cargado: carta superior visible y anuncio `Carta N de M`.
  await expect(page.locator(CARTA).first()).toBeVisible();
  const anuncio = page.getByRole('status').filter({ hasText: /^Carta \d+ de \d+$/ });
  await expect(anuncio).toHaveText(/^Carta 1 de \d+$/);

  await page.getByRole('button', { name: 'Guardar como favorito' }).click();

  // Feedback: la API acepta la decisión y el anuncio numera la carta siguiente.
  expect((await decision).status()).toBe(201);
  await expect(anuncio).toHaveText(/^Carta 2 de \d+$/);

  // Sin error de decisión y sin la CTA de sesión anónima.
  await expect(alertasDeApp(page)).toHaveCount(0);
  await expect(
    page.getByRole('heading', { name: 'Inicia sesión para guardar tus favoritos' }),
  ).toHaveCount(0);
});
