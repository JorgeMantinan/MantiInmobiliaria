'use client';

import { useState } from 'react';

type FotoInmuebleProps = Readonly<{
  /** URL https del backend o ruta relativa `/media/…`; `null` sin imagen. */
  src: string | null;
  alt: string;
  /** `eager` para la foto principal de la galería; `lazy` (por defecto) en listados. */
  carga?: 'lazy' | 'eager';
}>;

/**
 * ¿Es `src` una imagen renderizable?
 *
 * Sólo se aceptan dos orígenes: `https://` (backend/picsum) y la ruta relativa
 * AL MISMO ORIGEN `/media/…` (galerías locales de las viviendas). Todo lo demás
 * procedente de datos de la API — `javascript:`, `data:`, `http:`, `//evil.com/…`
 * — se rechaza y se trata como "sin imagen".
 *
 * El `typeof` es defensivo: un `undefined`/no-cadena que llegue en runtime
 * (dato ausente del backend) debe caer al fallback, no lanzar un TypeError
 * que tumbe la ficha entera.
 */
export function esRutaFotoSegura(src: string | null): src is string {
  if (typeof src !== 'string' || src === '') return false;
  if (src.startsWith('/media/')) return true;
  return /^https:\/\//i.test(src);
}

/**
 * Foto 4:3 con fallback: si no hay imagen o la URL falla se muestra una
 * superficie neutra con el mismo `alt` (nada de huecos rotos en la tarjeta).
 * Las miniaturas y las fotos no visibles usan `lazy`; la principal de la
 * galería se pinta con `eager` + `decoding="async"`.
 */
export function FotoInmueble({ src, alt, carga = 'lazy' }: FotoInmuebleProps) {
  const [falla, setFalla] = useState(false);

  if (!esRutaFotoSegura(src) || falla) {
    return (
      <div
        role="img"
        aria-label={alt}
        className="flex aspect-[4/3] w-full items-center justify-center bg-superficie-alta px-4 text-center text-sm text-texto-suave"
      >
        Sin imagen disponible
      </div>
    );
  }

  return (
    // Foto con URL externa o ruta local variable: `next/image` exigiría abrir
    // `remotePatterns` y sólo retrasaría el render de la tarjeta.
    // eslint-disable-next-line @next/next/no-img-element
    <img
      src={src}
      alt={alt}
      loading={carga}
      decoding="async"
      onError={() => setFalla(true)}
      className="aspect-[4/3] w-full bg-superficie-alta object-cover"
    />
  );
}
