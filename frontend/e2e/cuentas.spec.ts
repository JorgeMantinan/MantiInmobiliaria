import { expect, test } from '@playwright/test';
import { alertasDeApp, cuentaNueva, iniciarSesion, registrar } from './ayudas/cuentas';

/**
 * Flujos de cuenta contra la API real: registro `202` + auto-login (anti-
 * enumeración, issue #167), cierre y apertura de sesión, y credenciales
 * inválidas. El describe es serial porque el segundo test reutiliza la cuenta
 * alta en el primero: el suite sólo paga UN registro por ejecución (rate
 * limit de registro: 5/min por IP).
 */
test.describe.serial('cuentas', () => {
  let cuenta: ReturnType<typeof cuentaNueva> | null = null;

  test('el registro responde 202, inicia sesión y permite cerrarla', async ({ page }) => {
    cuenta = await registrar(page);

    // Cabecera identificada: enlaces de sesión + email del usuario.
    await expect(page.getByRole('link', { name: 'Favoritos' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Alertas' })).toBeVisible();

    // Cierre: el widget vuelve al estado anónimo (cookie revocada en el server).
    await page.getByRole('button', { name: 'Salir' }).click();
    await expect(page.getByRole('link', { name: 'Iniciar sesión' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Salir' })).toHaveCount(0);
  });

  test('volver a entrar con las mismas credenciales restaura la sesión', async ({ page }) => {
    if (cuenta === null) throw new Error('La cuenta del test anterior no está disponible');

    await page.goto('/');
    // Contexto de navegador nuevo: sin cookie, la cabecera empieza anónima.
    await expect(page.getByRole('button', { name: 'Salir' })).toHaveCount(0);

    await iniciarSesion(page, cuenta);
    await expect(page.getByRole('link', { name: 'Favoritos' })).toBeVisible();
  });
});

test('una contraseña incorrecta muestra el aviso genérico sin entrar', async ({ page }) => {
  const credenciales = cuentaNueva();

  await page.goto('/login');
  await page.getByLabel('Email', { exact: true }).fill(credenciales.email);
  await page.getByLabel('Contraseña', { exact: true }).fill('contraseña-que-no-es');

  await page.getByRole('button', { name: 'Iniciar sesión' }).click();

  // 401 del backend traducido a un aviso accesible; seguimos en /login.
  await expect(alertasDeApp(page)).toBeVisible();
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByRole('button', { name: 'Salir' })).toHaveCount(0);
});
