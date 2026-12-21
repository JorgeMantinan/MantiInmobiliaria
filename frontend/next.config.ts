import type { NextConfig } from "next";

/**
 * Cabeceras de seguridad estáticas (M2 de la revisión del PR #15). La CSP ya
 * NO vive aquí: necesita un nonce por petición y se construye en `src/proxy.ts`
 * (issue #39) — tenerla en ambos sitios duplicaría la cabecera.
 */
const cabecerasSeguridad = [
  { key: "X-Frame-Options", value: "DENY" },
  { key: "X-Content-Type-Options", value: "nosniff" },
  { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
  { key: "Strict-Transport-Security", value: "max-age=63072000; includeSubDomains" },
];

const nextConfig: NextConfig = {
  /**
   * Desactiva el streaming de metadata (issue #34): `generateMetadata` se
   * resuelve ANTES de abrir la respuesta, así que su `notFound()` fija un
   * 404 real. Con metadata en streaming Next envía un 200 primero y el 404
   * queda como soft-200 con `noindex`. Coste: el TTFB espera a la metadata
   * (en la ficha eso incluye el fetch al backend, que la página necesita
   * igualmente).
   *
   * Lo mismo aplica a un `loading.tsx` de segmento en `/inmuebles`: su
   * fallback arranca el streaming antes de que corra `generateMetadata` y
   * rompe el 404 (verificado con `curl` en local: 200 con los dos
   * `loading.tsx`, 404 sin ellos). Los esqueletos viven ahora en un
   * `<Suspense>` DENTRO de cada página, que sólo se monta ya resuelta la
   * metadata. Fijado por `e2e/seo.spec.ts`.
   */
  htmlLimitedBots: /.*/,
  async headers() {
    return [
      {
        source: "/(.*)",
        headers: cabecerasSeguridad,
      },
    ];
  },
};

export default nextConfig;
