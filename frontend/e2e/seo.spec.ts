import { expect, test } from '@playwright/test';

/**
 * Regresión de SEO del issue #34: status HTTP real y JSON-LD del portal.
 *
 * Usa sólo el fixture `request` (sin navegador) para poder leer el status de
 * la respuesta: los tests de página sólo ven la excepción de `notFound()` y
 * un soft-200 (200 + `noindex`) les pasaría inadvertido. Necesita el
 * frontend de producción con el backend real detrás (ver AGENTS.md → E2E).
 */

/** Extrae el JSON-LD (con nonce de la CSP) del HTML de una página. */
function jsonLdDe(html: string): Record<string, unknown> | null {
  const coincidencia = html.match(
    /<script type="application\/ld\+json" nonce="[^"]+"[^>]*>([\s\S]*?)<\/script>/,
  );
  return coincidencia === null ? null : (JSON.parse(coincidencia[1]) as Record<string, unknown>);
}

test('GET de un id inexistente responde 404 real, no soft-200', async ({ request }) => {
  const respuesta = await request.get('/inmuebles/999999');

  expect(respuesta.status()).toBe(404);
});

test('GET de un id no numérico responde 404 real', async ({ request }) => {
  const respuesta = await request.get('/inmuebles/abc');

  expect(respuesta.status()).toBe(404);
});

test('el listado embebe JSON-LD ItemList con nonce', async ({ request }) => {
  const listado = await request.get('/inmuebles');

  expect(listado.status()).toBe(200);
  const grafo = jsonLdDe(await listado.text());
  expect(grafo, 'falta el JSON-LD del listado').not.toBeNull();
  expect(grafo!['@type']).toBe('ItemList');
});

test('la ficha embebe JSON-LD RealEstateListing con nonce', async ({ request }) => {
  // El id sale del propio listado: el test no depende de un id del seed.
  const listado = await request.get('/inmuebles');
  expect(listado.status()).toBe(200);
  const id = (await listado.text()).match(/href="\/inmuebles\/(\d+)"/)?.[1];
  expect(id, 'el listado debe enlazar al menos una ficha').toBeTruthy();

  const ficha = await request.get(`/inmuebles/${id}`);
  expect(ficha.status()).toBe(200);

  const grafo = jsonLdDe(await ficha.text());
  expect(grafo, 'falta el JSON-LD de la ficha').not.toBeNull();
  expect(grafo!['@type']).toBe('RealEstateListing');
});
