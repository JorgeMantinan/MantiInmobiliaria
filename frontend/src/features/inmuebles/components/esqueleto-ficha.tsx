/**
 * Esqueleto de la ficha mientras el servidor resuelve la primera carga.
 *
 * Va como `fallback` de un `<Suspense>` DENTRO de la página (no como
 * `loading.tsx` de segmento): el shell flushea al instante y el 404 de
 * `generateMetadata` sigue llegando antes de que arranque el streaming.
 */
export function EsqueletoFicha() {
  return (
    <div role="status" className="mx-auto w-full max-w-5xl px-4 py-8 sm:px-6">
      <span className="sr-only">Cargando el inmueble…</span>
      <div aria-hidden="true" className="space-y-4">
        <div className="h-8 w-64 animate-pulse rounded-md bg-superficie-alta" />
        <div className="aspect-[4/3] w-full animate-pulse rounded-lg bg-superficie-alta" />
        <div className="h-72 w-full animate-pulse rounded-md border border-borde bg-superficie-alta" />
      </div>
    </div>
  );
}
