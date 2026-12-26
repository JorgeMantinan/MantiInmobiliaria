import { expect, test } from '@playwright/test';
import { registrar } from './ayudas/cuentas';

/**
 * Backoffice (`/admin`): guard de sesión, 403 para un usuario sin rol ADMIN y
 * el listado de inmuebles con el chip «Incluir eliminados» (PR #148).
 *
 * La cuenta de administración NO está en el repo (el seed sólo guarda el hash
 * BCrypt de `admin@manti.dev`), así que las pruebas autenticadas leen
 * `E2E_ADMIN_EMAIL` / `E2E_ADMIN_PASSWORD` y se SALTAN si faltan: local se
 * aprovisiona la cuenta con psql y en CI lo hace el job `e2e` en su BD efímera.
 */
type CredencialesAdmin = Readonly<{ email: string; password: string }>;

const credencialesAdmin: CredencialesAdmin | null =
  process.env.E2E_ADMIN_EMAIL !== undefined && process.env.E2E_ADMIN_PASSWORD !== undefined
    ? { email: process.env.E2E_ADMIN_EMAIL, password: process.env.E2E_ADMIN_PASSWORD }
    : null;

const RAZON_SIN_CREDENCIALES =
  'Sin E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD: la cuenta admin no puede aprovisionarse desde el test';

test('sin sesión, /admin ofrece el acceso al login', async ({ page }) => {
  await page.goto('/admin');

  await expect(page.getByRole('heading', { name: 'Backoffice', level: 1 })).toBeVisible();
  const cta = page.getByRole('link', { name: 'Inicia sesión' });
  await expect(cta).toBeVisible();
  await expect(cta).toHaveAttribute('href', '/login');
  // El contenido del backoffice no se pinta sin sesión.
  await expect(page.getByRole('navigation', { name: 'Secciones del backoffice' })).toHaveCount(0);
});

test('con un usuario sin rol ADMIN el backoffice responde 403', async ({ page }) => {
  await registrar(page);
  await page.goto('/admin');

  const denegado = page
    .getByRole('alert')
    .filter({ has: page.getByRole('heading', { name: 'Acceso denegado' }) });
  await expect(denegado).toBeVisible();
  await expect(denegado.getByText('Error 403')).toBeVisible();
  await expect(page.getByRole('navigation', { name: 'Secciones del backoffice' })).toHaveCount(0);
});

test('el listado admin muestra el total del seed y filtra con «Incluir eliminados»', async ({
  page,
}) => {
  test.skip(credencialesAdmin === null, RAZON_SIN_CREDENCIALES);
  const admin = credencialesAdmin as CredencialesAdmin;

  // Auditoría de las llamadas al endpoint admin (parámetro incluyeEliminados).
  const llamadasAdmin: string[] = [];
  page.on('request', (peticion) => {
    const url = peticion.url();
    if (url.includes('/api/v1/admin/inmuebles')) llamadasAdmin.push(url);
  });

  // Login con la cuenta de administración (flujo real del seed/ci).
  await page.goto('/login');
  await page.getByLabel('Email', { exact: true }).fill(admin.email);
  await page.getByLabel('Contraseña', { exact: true }).fill(admin.password);
  const llegaAlInicio = page.waitForURL((url) => url.pathname === '/');
  await page.getByRole('button', { name: 'Iniciar sesión' }).click();
  await llegaAlInicio;
  await expect(page.getByRole('link', { name: 'Admin' })).toBeVisible();

  await page.goto('/admin/inmuebles');
  await expect(page.getByRole('heading', { name: 'Inmuebles', level: 1 })).toBeVisible();

  // Total del seed dev (35 inmuebles) y filas con sus acciones de backoffice.
  await expect(page.getByText('35 inmuebles', { exact: false })).toBeVisible();
  const filas = page.locator('ul > li:has(h2)');
  await expect(filas.first()).toBeVisible();
  await expect(filas.first().getByRole('link', { name: 'Editar' })).toBeVisible();

  // Por defecto el filtro de borrados está FUERA: ni en la URL ni en la llamada.
  await expect(page.getByLabel('Incluir eliminados')).not.toBeChecked();
  await expect.poll(() => llamadasAdmin.length).toBeGreaterThan(0);
  expect(llamadasAdmin[0]).not.toContain('incluyeEliminados');

  // Chip «Incluir eliminados»: viaja en la URL y en la petición al backend.
  const audita = page.waitForResponse(
    (respuesta) =>
      respuesta.url().includes('/api/v1/admin/inmuebles') &&
      respuesta.url().includes('incluyeEliminados=true'),
  );
  await page.getByLabel('Incluir eliminados').check();
  await page.getByRole('button', { name: 'Buscar' }).click();

  await page.waitForURL(/incluyeEliminados=true/);
  expect((await audita).url()).toContain('incluyeEliminados=true');
  await expect(page.getByLabel('Incluir eliminados')).toBeChecked();

  // El seed no tiene borrados lógicos: el total se mantiene en 35.
  await expect(page.getByText('35 inmuebles', { exact: false })).toBeVisible();
  await expect(filas.first()).toBeVisible();
});
