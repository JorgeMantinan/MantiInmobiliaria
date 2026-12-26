import { expect, test } from '@playwright/test';
import { alertasDeApp } from './ayudas/cuentas';

/**
 * Solicitud de presupuesto a profesionales (`POST /api/v1/solicitudes`):
 * validación en cliente sin tocar la API y envío real con su confirmación.
 * El rate limit del endpoint es 10/hora por IP: si el suite se lanza muchas
 * veces seguidas en local, sube `AUTH_RATE_SOLICITUDES_PER_HOUR` (ver informe).
 */

test('el formulario valida antes de enviar y no llama a la API', async ({ page }) => {
  const envios: string[] = [];
  page.on('request', (peticion) => {
    if (peticion.method() === 'POST' && peticion.url().includes('/api/v1/solicitudes')) {
      envios.push(peticion.url());
    }
  });

  await page.goto('/profesionales');
  await page.getByRole('button', { name: 'Enviar solicitud' }).click();

  // Avisos de campo (nombre, email, municipio, descripción y gremios).
  await expect(alertasDeApp(page).first()).toBeVisible();
  await expect(page.getByLabel('Descripción del trabajo')).toHaveAttribute('aria-invalid', 'true');
  expect(envios).toHaveLength(0);
  // El formulario sigue en pantalla, sin confirmación.
  await expect(page.getByRole('heading', { name: 'Solicitud enviada' })).toHaveCount(0);
});

test('enviar una solicitud real muestra la confirmación con el gremio elegido', async ({ page }) => {
  // Se registra ANTES del submit para no perder la respuesta.
  const envio = page.waitForResponse(
    (respuesta) =>
      respuesta.url().includes('/api/v1/solicitudes') && respuesta.request().method() === 'POST',
  );

  await page.goto('/profesionales');
  await page.getByLabel('Tu nombre', { exact: true }).fill('Usuario E2E');
  await page.getByLabel('Email de contacto', { exact: true }).fill('e2e-solicitud@example.com');
  await page.getByLabel('Municipio', { exact: true }).fill('Madrid');
  await page
    .getByLabel('Descripción del trabajo', { exact: true })
    .fill('Necesito reparar una fuga de agua debajo del fregadero.');

  // Catálogo real del seed (12 gremios): se marca el primero. El checkbox es
  // `sr-only`, así que se pulsa SU etiqueta (la superficie real del control).
  const primerGremio = page.getByRole('checkbox').first();
  const idGremio = await primerGremio.getAttribute('id');
  expect(idGremio, 'el checkbox del gremio debe exponer su id').not.toBeNull();
  await page.locator(`label[for="${idGremio}"]`).click();
  await expect(primerGremio).toBeChecked();
  await expect(page.getByText(/de \d+ gremios seleccionados/)).toBeVisible();

  await page.getByRole('button', { name: 'Enviar solicitud' }).click();

  expect((await envio).status()).toBe(201);

  // Confirmación (`aria-live` polite) con el resumen de gremios.
  const confirmacion = page.getByRole('status').filter({
    has: page.getByRole('heading', { name: 'Solicitud enviada, te contactarán los profesionales' }),
  });
  await expect(confirmacion).toBeVisible();
  await expect(confirmacion.getByRole('heading', { name: 'Gremios seleccionados' })).toBeVisible();
  await expect(confirmacion.getByRole('listitem')).toHaveCount(1);
  await expect(confirmacion.getByRole('link', { name: 'Volver al inicio' })).toHaveAttribute(
    'href',
    '/',
  );
});
