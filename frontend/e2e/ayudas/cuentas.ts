import { expect, type Page } from '@playwright/test';

/**
 * Ayudas de E2E para los flujos que necesitan una cuenta real.
 *
 * El registro da de alta un usuario REAL en la BD (no existe endpoint de
 * borrado de cuentas), así que cada ejecución usa un email único
 * `e2e-<sello>@example.com`: determinista dentro del run y sin colisionar con
 * los de ejecuciones anteriores (mismo patrón que los `it-%` de los tests
 * backend). En CI la BD es desechable; en local se pueden purgar las filas
 * `e2e-%` con psql al terminar.
 *
 * La contraseña es aleatoria además por HIBP: el registro rechaza las
 * contraseñas comprometidas por k-anonimato, así que no puede ser una fija.
 */

export type CuentaE2E = Readonly<{ email: string; password: string }>;

/**
 * Avisos de error de la APLICACIÓN (role="alert" dentro de `main`).
 *
 * Se acotan a `main` porque Next monta además, fuera del layout, su route
 * announcer en un shadow DOM (`<next-route-announcer>` con un `div[role=alert]`
 * vacío): es ruido de accesibilidad del framework, no un error de la app, y
 * cualquier barrido global de `role="alert"` lo encontraría siempre.
 */
export function alertasDeApp(page: Page) {
  return page.locator('main [role="alert"]');
}

/** Credenciales nuevas, coherentes entre sí y no pwned. */
export function cuentaNueva(): CuentaE2E {
  const sello = `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
  return { email: `e2e-${sello}@example.com`, password: `E2e-${sello}` };
}

/** Cabecera identificada: el email del usuario y el cierre de sesión. */
export async function expectSesionIniciada(page: Page, email: string): Promise<void> {
  await expect(page.getByRole('button', { name: 'Salir' })).toBeVisible();
  await expect(page.getByText(email, { exact: true })).toBeVisible();
}

/**
 * Rellena `/registro` y espera el auto-login: el backend responde `202` y el
 * formulario pide la sesión con las mismas credenciales antes de navegar a `/`.
 * El `waitForURL` se registra ANTES del clic para no perder la navegación.
 */
export async function registrar(page: Page): Promise<CuentaE2E> {
  const cuenta = cuentaNueva();

  await page.goto('/registro');
  await page.getByLabel('Nombre', { exact: true }).fill('Usuario E2E');
  await page.getByLabel('Email', { exact: true }).fill(cuenta.email);
  await page.getByLabel('Contraseña', { exact: true }).fill(cuenta.password);
  await page.getByLabel('Repite la contraseña', { exact: true }).fill(cuenta.password);

  const llegaAlInicio = page.waitForURL((url) => url.pathname === '/');
  await page.getByRole('button', { name: 'Crear cuenta' }).click();
  await llegaAlInicio;

  await expectSesionIniciada(page, cuenta.email);
  return cuenta;
}

/** Abre `/login`, entra con las credenciales dadas y valida la cabecera. */
export async function iniciarSesion(page: Page, cuenta: CuentaE2E): Promise<void> {
  await page.goto('/login');
  await page.getByLabel('Email', { exact: true }).fill(cuenta.email);
  await page.getByLabel('Contraseña', { exact: true }).fill(cuenta.password);

  const llegaAlInicio = page.waitForURL((url) => url.pathname === '/');
  await page.getByRole('button', { name: 'Iniciar sesión' }).click();
  await llegaAlInicio;

  await expectSesionIniciada(page, cuenta.email);
}
