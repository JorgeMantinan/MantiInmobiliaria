import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  listarInmueblesServer,
  obtenerInmuebleServer,
  REVALIDATE_FICHA_SEGUNDOS,
  REVALIDATE_LISTADO_SEGUNDOS,
} from '@/features/inmuebles/api-server';
import type { InmuebleDetalle } from '@/features/inmuebles/types';
import { ApiError } from '@/lib/api';

const fetchMock = vi.fn<(ruta: string, init?: RequestInit) => Promise<Response>>();

/** Opciones del `fetch` con la extensión `next` de Next.js. */
type OpcionesFetch = RequestInit & { next?: { revalidate: number } };

const DETALLE: InmuebleDetalle = {
  id: 7,
  titulo: 'Piso céntrico con ascensor',
  descripcion: 'Luminoso piso reformado.',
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
  imagenUrl: '/media/inmuebles/7/portada.jpg',
  destacado: true,
  createdAt: '2026-01-01T10:00:00Z',
  updatedAt: null,
  media: [],
};

function json(cuerpo: unknown, status = 200): Response {
  return new Response(JSON.stringify(cuerpo), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

function problem(
  status: number,
  title: string,
  detail: string,
  errors: readonly { field?: string; message: string }[] = [],
): Response {
  return new Response(JSON.stringify({ title, status, detail, errors }), {
    status,
    headers: { 'Content-Type': 'application/problem+json' },
  });
}

function opcionesDe(peticion: number): OpcionesFetch {
  return (fetchMock.mock.calls[peticion][1] ?? {}) as OpcionesFetch;
}

/** Lanza la promesa y devuelve la `ApiError` esperada (o falla el test). */
async function capturarApiError(promesa: Promise<unknown>): Promise<ApiError> {
  const error = await promesa.then(
    () => null,
    (errorDeCarga: unknown) => errorDeCarga,
  );
  expect(error, 'se esperaba una ApiError y la promesa resolvió').toBeInstanceOf(ApiError);
  return error as ApiError;
}

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal('fetch', fetchMock);
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('api-server (fetch del servidor)', () => {
  it('devuelveElCuerpoParseadoYCacheaLaFichaUnaHora', async () => {
    fetchMock.mockResolvedValue(json(DETALLE));

    const inmueble = await obtenerInmuebleServer(7);

    expect(inmueble.id).toBe(7);
    expect(inmueble.titulo).toBe(DETALLE.titulo);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(fetchMock.mock.calls[0][0]).toContain('/api/v1/inmuebles/7');
    expect(opcionesDe(0).next).toEqual({ revalidate: REVALIDATE_FICHA_SEGUNDOS });
    // Tope de espera: si la API cuelga, la página degrada en vez de bloquear.
    expect(opcionesDe(0).signal).toBeInstanceOf(AbortSignal);
  });

  it('traduceEl404DeLaApiAApiErrorConElStatusYElDetalle', async () => {
    fetchMock.mockResolvedValue(problem(404, 'Not Found', 'El inmueble no existe.'));

    const error = await capturarApiError(obtenerInmuebleServer(999999));

    expect(error.status).toBe(404);
    expect(error.detail).toBe('El inmueble no existe.');
  });

  it('traduceElProblemDetailDeValidacionAApiErrorConLosCampos', async () => {
    fetchMock.mockResolvedValue(
      problem(400, 'Bad Request', 'Precio inválido.', [
        { field: 'precio', message: 'Debe ser positivo' },
      ]),
    );

    const error = await capturarApiError(obtenerInmuebleServer(7));

    expect(error.status).toBe(400);
    expect(error.errors).toEqual([{ field: 'precio', message: 'Debe ser positivo' }]);
    expect(error.type).toBe('');
  });

  it('anteUn500SinCuerpoDevuelveApiErrorConElStatus', async () => {
    fetchMock.mockResolvedValue(new Response('', { status: 500 }));

    const error = await capturarApiError(listarInmueblesServer({}));

    expect(error.status).toBe(500);
    expect(error.detail).toBe('El servidor ha devuelto un error (500).');
  });

  it('anteFalloDeRedOTimeoutDevuelveApiErrorDeConexion', async () => {
    fetchMock.mockRejectedValueOnce(new TypeError('fetch failed'));

    const errorDeRed = await capturarApiError(obtenerInmuebleServer(7));

    expect(errorDeRed.status).toBe(0);
    expect(errorDeRed.title).toBe('Error de conexión');

    fetchMock.mockRejectedValueOnce(new DOMException('The operation was aborted.', 'AbortError'));

    const errorDeTimeout = await capturarApiError(obtenerInmuebleServer(7));

    expect(errorDeTimeout.status).toBe(0);
    expect(errorDeTimeout.detail).toBe('No se ha podido contactar con el servidor.');
  });

  it('aplicaUnaCaducidadDistintaPorRutaListadoCincoMinutosFichaUnaHora', async () => {
    fetchMock.mockResolvedValue(json({ content: [], nextCursor: null, totalElements: 0 }));
    await listarInmueblesServer({});
    fetchMock.mockResolvedValue(json(DETALLE));
    await obtenerInmuebleServer(7);

    expect(opcionesDe(0).next).toEqual({ revalidate: REVALIDATE_LISTADO_SEGUNDOS });
    expect(opcionesDe(1).next).toEqual({ revalidate: REVALIDATE_FICHA_SEGUNDOS });
    expect(REVALIDATE_LISTADO_SEGUNDOS).toBeLessThan(REVALIDATE_FICHA_SEGUNDOS);
  });
});
