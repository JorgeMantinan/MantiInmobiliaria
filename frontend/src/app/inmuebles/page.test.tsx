import type { ReactElement, ReactNode } from 'react';
import { Suspense } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import InmueblesPage, { generateMetadata, ResultadosListado } from '@/app/inmuebles/page';
import { listarInmueblesServer } from '@/features/inmuebles/api-server';
import type { FiltrosInmuebles, InmuebleResumen, PaginaInmuebles } from '@/features/inmuebles/types';
import { ApiError } from '@/lib/api';
import { urlAbsoluta } from '@/lib/seo';

const url = vi.hoisted(() => ({ actual: '' }));

vi.mock('@/features/inmuebles/api-server', () => ({
  obtenerInmuebleServer: vi.fn(),
  listarInmueblesServer: vi.fn(),
}));

vi.mock('next/headers', () => ({
  headers: vi.fn(async () => new Headers({ 'x-nonce': 'nonce-prueba' })),
}));

vi.mock('next/navigation', () => ({
  notFound: vi.fn(() => {
    throw new Error('NEXT_NOT_FOUND');
  }),
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  useSearchParams: () => new URLSearchParams(url.actual),
}));

vi.mock('next/link', () => ({
  default: ({ href, children }: { href: string; children: ReactNode }) => (
    <a href={href}>{children}</a>
  ),
}));

function resumen(id: number, titulo: string): InmuebleResumen {
  return {
    id,
    titulo,
    precio: 200000,
    tipo: 'PISO',
    estado: 'VENTA',
    superficieM2: 96,
    habitaciones: 3,
    banios: 1,
    municipio: 'Madrid',
    provincia: 'Madrid',
    imagenUrl: null,
    destacado: false,
    totalFotos: 3,
    lat: 40.4168,
    lng: -3.7038,
    createdAt: '2026-01-01T10:00:00Z',
  };
}

function pagina(content: readonly InmuebleResumen[]): PaginaInmuebles {
  return {
    content,
    page: 0,
    nextCursor: null,
    totalElements: content.length,
    totalPages: content.length > 0 ? 1 : 0,
  };
}

const searchParams = (params: Record<string, string>) => ({
  searchParams: Promise.resolve(params),
});

/** Extrae y parsea el JSON-LD del HTML renderizado. */
function jsonLdDe(html: string): Record<string, unknown> {
  const coincidencia = html.match(
    /<script type="application\/ld\+json"[^>]*>([\s\S]*?)<\/script>/,
  );
  expect(coincidencia, 'no se encontró el bloque JSON-LD en el HTML').not.toBeNull();
  return JSON.parse(coincidencia![1]) as Record<string, unknown>;
}

beforeEach(() => {
  vi.clearAllMocks();
  url.actual = '';
});

describe('generateMetadata del listado', () => {
  it('sinFiltrosUsaElTituloYLaDescripcionBase', async () => {
    const metadata = await generateMetadata(searchParams({}));

    expect(metadata.title).toBe('Inmuebles en venta y alquiler | MantiInmobiliaria');
    expect(metadata.description).toContain('Busca pisos, casas, áticos y locales');
    expect(metadata.alternates?.canonical).toBe(urlAbsoluta('/inmuebles'));
  });

  it('describeLosFiltrosDeLaUrlEnTituloCanonicalYOg', async () => {
    const metadata = await generateMetadata(
      searchParams({ estado: 'VENTA', municipio: 'Madrid', precioMax: '200000' }),
    );

    expect(metadata.title).toBe(
      'Viviendas en venta en Madrid hasta 200.000\u00a0€ | MantiInmobiliaria',
    );
    expect(metadata.description).toContain('Viviendas en venta en Madrid hasta 200.000\u00a0€');
    expect(metadata.alternates?.canonical).toBe(
      urlAbsoluta('/inmuebles?estado=VENTA&municipio=Madrid&precioMax=200000'),
    );
    expect(metadata.openGraph?.title).toBe(metadata.title);
  });

  it('descartaLosParametrosQueNoSonFiltros', async () => {
    const metadata = await generateMetadata(searchParams({ vista: 'mapa', tipo: 'CASA' }));

    expect(metadata.title).toBe('Casas | MantiInmobiliaria');
    expect(metadata.alternates?.canonical).toBe(urlAbsoluta('/inmuebles?tipo=CASA'));
  });
});

describe('InmueblesPage (shell)', () => {
  it('envuelveLosResultadosEnSuspenseParaFlushearElShellAlInstante', async () => {
    // El `await` de la API vive en el hijo: el esqueleto sale en el primer
    // byte y no se espera a la API para pintar nada.
    const arbol = await InmueblesPage(searchParams({ municipio: 'Madrid' }));

    expect(arbol.type).toBe(Suspense);
    const hijo = arbol.props.children as ReactElement<{
      filtros: FiltrosInmuebles;
      nonce?: string;
    }>;
    expect(hijo.type).toBe(ResultadosListado);
    expect(hijo.props.filtros).toEqual({ municipio: 'Madrid' });
    expect(hijo.props.nonce).toBe('nonce-prueba');
  });
});

describe('ResultadosListado (HTML)', () => {
  it('embebeItemListParseableConNonceYLasTarjetasYaRenderizadasEnElServidor', async () => {
    url.actual = 'municipio=Madrid';
    vi.mocked(listarInmueblesServer).mockResolvedValue(
      pagina([resumen(1, 'Piso en Chamberí'), resumen(2, 'Casa en Colmenar')]),
    );

    const html = renderToStaticMarkup(
      await ResultadosListado({ filtros: { municipio: 'Madrid' }, nonce: 'nonce-prueba' }),
    );

    expect(listarInmueblesServer).toHaveBeenCalledWith({ municipio: 'Madrid' });
    const grafo = jsonLdDe(html);
    expect(grafo['@type']).toBe('ItemList');
    expect(grafo.numberOfItems).toBe(2);
    const elementos = grafo.itemListElement as Record<string, unknown>[];
    expect(elementos[0].url).toContain('/inmuebles/1');
    expect(elementos[1].url).toContain('/inmuebles/2');
    // Sin el nonce de la CSP, el navegador (y los rastreadores) bloquean el script.
    expect(html).toContain('nonce="nonce-prueba"');
    // SSR de la primera página: el recuento y las tarjetas van en el HTML.
    expect(html).toContain('Mostrando 2 de 2 inmuebles');
    expect(html).toContain('Piso en Chamberí');
    expect(html).toContain('Casa en Colmenar');
  });

  it('conLaApiCaidaElListadoNoRompeNiInventaJsonLd', async () => {
    vi.mocked(listarInmueblesServer).mockRejectedValue(
      new ApiError(0, 'Error de conexión', 'No se ha podido contactar con el servidor.'),
    );

    const html = renderToStaticMarkup(await ResultadosListado({ filtros: {} }));

    expect(html).not.toContain('application/ld+json');
    // Esqueleto de la ruta: el listado pedirá la página desde el navegador.
    expect(html).toContain('Cargando inmuebles');
  });
});
