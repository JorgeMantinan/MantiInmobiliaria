import type { ReactElement, ReactNode } from 'react';
import { Suspense } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import PaginaInmueble, { FichaServida, generateMetadata } from '@/app/inmuebles/[id]/page';
import { obtenerInmuebleServer } from '@/features/inmuebles/api-server';
import type { InmuebleDetalle } from '@/features/inmuebles/types';
import { ApiError } from '@/lib/api';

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
  useSearchParams: () => new URLSearchParams(''),
}));

vi.mock('next/link', () => ({
  default: ({ href, children }: { href: string; children: ReactNode }) => (
    <a href={href}>{children}</a>
  ),
}));

// Leaflet sólo vive en el navegador: se sustituye por un doble en jsdom.
vi.mock('@/features/inmuebles/components/mapa-detalle-wrapper', () => ({
  MapaDetalleWrapper: () => <div data-testid="mapa-detalle" />,
}));

const DETALLE: InmuebleDetalle = {
  id: 7,
  titulo: 'Piso céntrico con ascensor',
  descripcion: 'Luminoso piso reformado.\nSegunda planta con ascensor.',
  precio: 245000,
  superficieM2: 96,
  habitaciones: 3,
  banios: 1,
  tipo: 'PISO',
  estado: 'VENTA',
  direccion: 'Calle Mayor 1, 3º B',
  codigoPostal: '28013',
  municipio: 'Madrid',
  provincia: 'Madrid',
  codigoIne: null,
  lat: 40.4168,
  lng: -3.7038,
  imagenUrl: 'https://picsum.photos/seed/inm7/800/600',
  destacado: true,
  createdAt: '2026-01-01T10:00:00Z',
  updatedAt: '2026-01-02T10:00:00Z',
  media: [],
};

const params = (id: string) => ({ params: Promise.resolve({ id }) });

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
});

describe('generateMetadata de la ficha', () => {
  it('conElInmuebleRealDevuelveTituloDescripcionCanonicalYOpenGraph', async () => {
    vi.mocked(obtenerInmuebleServer).mockResolvedValue(DETALLE);

    const metadata = await generateMetadata(params('7'));

    expect(obtenerInmuebleServer).toHaveBeenCalledWith(7);
    expect(metadata.title).toBe('Piso céntrico con ascensor | MantiInmobiliaria');
    expect(metadata.description).toBe('Luminoso piso reformado. Segunda planta con ascensor.');
    expect(metadata.alternates?.canonical).toContain('/inmuebles/7');
    expect(metadata.openGraph?.title).toBe(metadata.title);
    expect(metadata.openGraph?.url).toContain('/inmuebles/7');
    const imagenes = metadata.openGraph?.images;
    const lista = (Array.isArray(imagenes) ? imagenes : imagenes !== undefined ? [imagenes] : []).map(
      (imagen) =>
        typeof imagen === 'string' ? imagen : imagen instanceof URL ? imagen.href : imagen.url,
    );
    expect(lista[0]).toBe('https://picsum.photos/seed/inm7/800/600');
    const twitter = metadata.twitter as { card?: string } | undefined;
    expect(twitter?.card).toBe('summary_large_image');
  });

  it('conIdInexistenteLanzaNotFoundEnGenerateMetadata', async () => {
    // El 404 se resuelve en `generateMetadata`, que con `htmlLimitedBots`
    // bloquea antes de abrir la respuesta: sólo así el status es 404 real
    // (si se lanza durante el render sale un soft-200 con `noindex`).
    vi.mocked(obtenerInmuebleServer).mockRejectedValue(
      new ApiError(404, 'Not Found', 'El inmueble no existe.'),
    );

    await expect(generateMetadata(params('999999'))).rejects.toThrow('NEXT_NOT_FOUND');
  });

  it('conIdInvalidoDeLaUrlDevuelve404SinConsultarLaApi', async () => {
    await expect(generateMetadata(params('abc;drop'))).rejects.toThrow('NEXT_NOT_FOUND');
    expect(obtenerInmuebleServer).not.toHaveBeenCalled();
  });

  it('conLaApiCaidaUsaMetadataGenericaSinRomper', async () => {
    vi.mocked(obtenerInmuebleServer).mockRejectedValue(
      new ApiError(0, 'Error de conexión', 'No se ha podido contactar con el servidor.'),
    );

    const metadata = await generateMetadata(params('7'));

    expect(metadata.title).toBe('Inmueble | MantiInmobiliaria');
    expect(metadata.description).toContain('Detalles, características');
  });
});

describe('PaginaInmueble (shell)', () => {
  it('envuelveLaFichaEnSuspenseParaFlushearElShellAlInstante', async () => {
    // El `await` de la API vive en el hijo: el esqueleto sale en el primer
    // byte y no se espera a la API para pintar nada.
    const arbol = await PaginaInmueble(params('7'));

    expect(arbol.type).toBe(Suspense);
    const hijo = arbol.props.children as ReactElement<{ id: number; nonce?: string }>;
    expect(hijo.type).toBe(FichaServida);
    expect(hijo.props.id).toBe(7);
    expect(hijo.props.nonce).toBe('nonce-prueba');
  });

  it('conIdInvalidoLanzaNotFoundAntesDeMontarElSuspense', async () => {
    await expect(PaginaInmueble(params('0'))).rejects.toThrow('NEXT_NOT_FOUND');
    expect(obtenerInmuebleServer).not.toHaveBeenCalled();
  });
});

describe('FichaServida (HTML)', () => {
  it('embebeJsonLdParseableConNonceYElAnuncioRenderizadoEnElServidor', async () => {
    vi.mocked(obtenerInmuebleServer).mockResolvedValue(DETALLE);

    const html = renderToStaticMarkup(await FichaServida({ id: 7, nonce: 'nonce-prueba' }));
    const grafo = jsonLdDe(html);

    expect(grafo['@type']).toBe('RealEstateListing');
    expect(grafo.url).toContain('/inmuebles/7');
    expect(grafo.name).toBe(DETALLE.titulo);
    expect((grafo.offers as Record<string, unknown>).price).toBe(245000);
    expect((grafo.about as Record<string, unknown>)['@type']).toBe('Apartment');
    // Sin el nonce de la CSP, el navegador (y los rastreadores) bloquean el script.
    expect(html).toContain('nonce="nonce-prueba"');
    // El anuncio (título y precio) viaja en el HTML: no hace falta JS para leerlo.
    expect(html).toContain('Piso céntrico con ascensor');
    expect(html).toMatch(/245\.000\s€/);
  });

  it('conLaApiCaidaLaFichaSigueRenderizandoSinJsonLd', async () => {
    vi.mocked(obtenerInmuebleServer).mockRejectedValue(
      new ApiError(0, 'Error de conexión', 'No se ha podido contactar con el servidor.'),
    );

    const html = renderToStaticMarkup(await FichaServida({ id: 7, nonce: 'nonce-prueba' }));

    expect(html).not.toContain('application/ld+json');
    // Estado de carga del cliente: la ficha reintenta desde el navegador.
    expect(html).toContain('Cargando el inmueble');
  });

  it('conUnIdQueNoExisteLanzaNotFound', async () => {
    // Es el contenido (no generateMetadata) el que convierte el 404 de la API
    // en el 404 de la ruta cuando la metadata no lo ha detectado.
    vi.mocked(obtenerInmuebleServer).mockRejectedValue(
      new ApiError(404, 'Not Found', 'El inmueble no existe.'),
    );

    await expect(FichaServida({ id: 999999 })).rejects.toThrow('NEXT_NOT_FOUND');
  });
});
