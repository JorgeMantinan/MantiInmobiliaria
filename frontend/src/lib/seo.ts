/**
 * Utilidades de SEO compartidas por las páginas públicas: URL del portal,
 * URLs absolutas (Open Graph, canónicas, JSON-LD) y serialización segura de
 * JSON-LD. Sin estado ni dependencias del navegador: se usa en server
 * components, pero también puede importarla cualquier módulo cliente.
 */

/**
 * Origen del portal. `NEXT_PUBLIC_SITE_URL` manda (dominio real en
 * producción); en Vercel se cae a `VERCEL_URL` (sólo servidor, no viaja al
 * navegador) y en local a `http://localhost:3000`.
 */
const entorno =
  process.env.NEXT_PUBLIC_SITE_URL ??
  (process.env.VERCEL_URL !== undefined && process.env.VERCEL_URL !== ""
    ? `https://${process.env.VERCEL_URL}`
    : undefined);

/** Origen del sitio sin barra final, p. ej. `https://manti.example`. */
export const SITE_URL = (entorno ?? "http://localhost:3000").replace(/\/+$/, "");

/**
 * Ruta relativa → URL absoluta. Las URLs ya absolutas (o de otro origen)
 * se devuelven tal cual para no duplicar el dominio.
 */
export function urlAbsoluta(ruta: string): string {
  if (/^[a-z][a-z0-9+.-]*:/i.test(ruta) || ruta.startsWith("//")) {
    return ruta;
  }
  return `${SITE_URL}${ruta.startsWith("/") ? "" : "/"}${ruta}`;
}

/**
 * Serializa datos a JSON listo para un `<script type="application/ld+json">`.
 *
 * El `<` se escapa como `\u003c`: así ningún contenido con `</script>`
 * (títulos o descripciones con HTML) puede cerrar el tag y romper la página
 * o inyectar script — patrón anti-XSS estándar del JSON-LD. El JSON sigue
 * siendo válido: `\u003c` es una escape legal de Unicode.
 */
export function serializarJsonLd(datos: object): string {
  return JSON.stringify(datos).replace(/</g, "\\u003c");
}
