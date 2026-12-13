import type { Metadata } from 'next';
import { headers } from 'next/headers';
import { notFound } from 'next/navigation';
import { JsonLd } from '@/components/ui/json-ld';
import { obtenerInmuebleServer } from '@/features/inmuebles/api-server';
import { DetalleInmueble } from '@/features/inmuebles/components/detalle-inmueble';
import {
  construirListingFicha,
  DESCRIPCION_GENERICA,
  descripcionFicha,
  imagenesInmueble,
  MARCA,
  tituloFicha,
} from '@/features/inmuebles/seo';
import type { InmuebleDetalle } from '@/features/inmuebles/types';
import { esApiError } from '@/lib/api';
import { urlAbsoluta } from '@/lib/seo';

type Props = Readonly<{ params: Promise<{ id: string }> }>;

/** Id válido: sólo dígitos y mayor que cero (coincide con el 404 de la ruta). */
function idValido(id: string): boolean {
  return /^\d+$/.test(id) && Number(id) > 0;
}

type CargaFicha =
  | Readonly<{ fase: 'ok'; inmueble: InmuebleDetalle }>
  | Readonly<{ fase: 'no-existe' }>
  | Readonly<{ fase: 'fallo' }>;

/**
 * Carga del inmueble en el servidor (caché ISR de datos) SIN lanzar aquí.
 *
 * `notFound()` sólo se llama desde el COMPONENTE de la página: Next fija el
 * status 404 cuando el interrupt se lanza durante el render, pero si se lanza
 * en `generateMetadata` (o ya arrancó el streaming) la respuesta se queda en
 * un 200 con `noindex`, el soft-404 del issue #34.
 */
async function cargarFicha(id: number): Promise<CargaFicha> {
  try {
    return { fase: 'ok', inmueble: await obtenerInmuebleServer(id) };
  } catch (errorDeCarga: unknown) {
    return esApiError(errorDeCarga) && errorDeCarga.status === 404
      ? { fase: 'no-existe' }
      : { fase: 'fallo' };
  }
}

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const { id } = await params;
  // `notFound()` aquí (y no sólo en la página): con `htmlLimitedBots` en el
  // config, `generateMetadata` se resuelve ANTES de abrir la respuesta, así
  // que el interrupt fija un 404 real. Lanzado sólo durante el render —o con
  // metadata en streaming— Next ya ha enviado un 200 y el404 queda como
  // soft-200 con `noindex` (issue #34).
  if (!idValido(id)) {
    notFound();
  }

  const carga = await cargarFicha(Number(id));
  if (carga.fase === 'no-existe') {
    notFound();
  }
  if (carga.fase === 'fallo') {
    // API no disponible: metadata genérica en vez de inventar datos.
    return { title: `Inmueble | ${MARCA}`, description: DESCRIPCION_GENERICA };
  }

  const inmueble = carga.inmueble;
  const url = urlAbsoluta(`/inmuebles/${id}`);
  const titulo = tituloFicha(inmueble);
  const description = descripcionFicha(inmueble);
  const imagenes = imagenesInmueble(inmueble);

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
      ...(imagenes.length > 0 ? { images: imagenes.map((imagen) => ({ url: imagen })) } : {}),
    },
    twitter: {
      card: imagenes.length > 0 ? 'summary_large_image' : 'summary',
      title: titulo,
      description,
      ...(imagenes.length > 0 ? { images: [...imagenes] } : {}),
    },
  };
}

/**
 * Ficha SSR: los datos (y el JSON-LD) viajan en el HTML del servidor con
 * caché de 1 h; si la API no responde, el cliente reintenta como hasta ahora.
 */
export default async function PaginaInmueble({ params }: Props) {
  const { id } = await params;
  if (!idValido(id)) {
    notFound();
  }
  const carga = await cargarFicha(Number(id));
  if (carga.fase === 'no-existe') {
    notFound();
  }
  const nonce = (await headers()).get('x-nonce') ?? undefined;

  if (carga.fase === 'fallo') {
    // API no responde: sin SSR de datos; el cliente reintenta como hasta ahora.
    return <DetalleInmueble id={Number(id)} />;
  }

  const inmueble = carga.inmueble;
  const url = urlAbsoluta(`/inmuebles/${id}`);
  return (
    <>
      <JsonLd datos={construirListingFicha(inmueble, url)} nonce={nonce} />
      {/* `key`: al cambiar de id se remonta con el `inicial` nuevo (sin datos
          del servidor, el componente ya reintenta desde el navegador). */}
      <DetalleInmueble key={id} id={Number(id)} inicial={inmueble} />
    </>
  );
}
