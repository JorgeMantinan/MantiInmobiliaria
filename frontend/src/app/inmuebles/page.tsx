import type { Metadata } from 'next';
import { headers } from 'next/headers';
import { Suspense } from 'react';
import { JsonLd } from '@/components/ui/json-ld';
import { listarInmueblesServer } from '@/features/inmuebles/api-server';
import { ListadoCargando } from '@/features/inmuebles/components/estados-listado';
import { ListadoInmuebles } from '@/features/inmuebles/components/listado-inmuebles';
import type { DatosInicialesListado } from '@/features/inmuebles/hooks/use-listado-inmuebles';
import { leerFiltros, queryListado } from '@/features/inmuebles/filtros';
import {
  construirItemList,
  descripcionListado,
  MARCA,
  tituloListado,
} from '@/features/inmuebles/seo';
import type { FiltrosInmuebles } from '@/features/inmuebles/types';
import { urlAbsoluta } from '@/lib/seo';

type SearchParams = Promise<Record<string, string | string[] | undefined>>;
type Props = Readonly<{ searchParams: SearchParams }>;

/**
 * `searchParams` (Next) → contenedor de parámetros: los arrays se expanden
 * como en una URL real y `leerFiltros` se queda con el primer valor.
 */
function aParametros(params: Record<string, string | string[] | undefined>): URLSearchParams {
  const search = new URLSearchParams();
  for (const [clave, valor] of Object.entries(params)) {
    if (Array.isArray(valor)) {
      for (const elemento of valor) search.append(clave, elemento);
    } else if (valor !== undefined) {
      search.append(clave, valor);
    }
  }
  return search;
}

function filtrosDeUrl(params: Record<string, string | string[] | undefined>): FiltrosInmuebles {
  return leerFiltros(aParametros(params));
}

function urlListadoDe(filtros: FiltrosInmuebles): string {
  return urlAbsoluta(`/inmuebles${queryListado(filtros, 'lista')}`);
}

/**
 * Primera página en el servidor (SSR con caché de datos). Si la API no está,
 * `undefined`: el listado la pedirá desde el navegador como hasta ahora.
 */
async function primeraPagina(filtros: FiltrosInmuebles): Promise<DatosInicialesListado | undefined> {
  try {
    const pagina = await listarInmueblesServer(filtros);
    return {
      filtros,
      inmuebles: pagina.content,
      cursor: pagina.nextCursor,
      total: pagina.totalElements,
    };
  } catch {
    return undefined;
  }
}

/**
 * Listado público: la página es server (metadata + SSR de la primera página
 * y del JSON-LD) y el listado es cliente porque los filtros se leen de la URL
 * con `useSearchParams` y se escriben con `router.replace`. El `Suspense` es
 * obligatorio para poder prerenderizar el esqueleto de la ruta.
 */
export async function generateMetadata({ searchParams }: Props): Promise<Metadata> {
  const filtros = filtrosDeUrl(await searchParams);
  const titulo = `${tituloListado(filtros)} | ${MARCA}`;
  const description = descripcionListado(filtros);
  const url = urlListadoDe(filtros);

  return {
    title: titulo,
    description,
    alternates: { canonical: url },
    openGraph: {
      title: titulo,
      description,
      url,
      siteName: MARCA,
      locale: 'es_ES',
      type: 'website',
    },
  };
}

export default async function InmueblesPage({ searchParams }: Props) {
  const filtros = filtrosDeUrl(await searchParams);
  const nonce = (await headers()).get('x-nonce') ?? undefined;

  // El `await` de la API vive DENTRO del hijo: el shell (esqueleto) flushea
  // al instante y el primer pintado no espera a la API.
  return (
    <Suspense
      fallback={
        <div className="mx-auto w-full max-w-6xl px-4 py-8 sm:px-6">
          <ListadoCargando />
        </div>
      }
    >
      <ResultadosListado filtros={filtros} nonce={nonce} />
    </Suspense>
  );
}

/** Primera página + JSON-LD por debajo del shell; si la API falla, sin datos. */
export async function ResultadosListado({
  filtros,
  nonce,
}: Readonly<{ filtros: FiltrosInmuebles; nonce?: string }>) {
  const datosIniciales = await primeraPagina(filtros);

  return (
    <>
      {datosIniciales !== undefined ? (
        <JsonLd
          datos={construirItemList(datosIniciales.inmuebles, urlListadoDe(filtros))}
          nonce={nonce}
        />
      ) : null}
      <ListadoInmuebles datosIniciales={datosIniciales} />
    </>
  );
}
