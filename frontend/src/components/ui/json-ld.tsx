import { serializarJsonLd } from '@/lib/seo';

type JsonLdProps = Readonly<{
  /** Datos schema.org ya construidos (nunca texto libre sin serializar). */
  readonly datos: object;
  /** Nonce de la CSP de la petición (`src/proxy.ts`); sin él el navegador bloquea el script. */
  readonly nonce?: string;
}>;

/**
 * Bloque JSON-LD embebido en el HTML del servidor.
 *
 * `dangerouslySetInnerHTML` es imprescindible aquí (React escapa el contenido
 * de los `<script>`), pero el contenido sale de `serializarJsonLd`, que
 * escapea `<` como `\u003c`: ningún título/descripción puede cerrar el tag.
 * Es un server component: no lleva `'use client'` ni estado.
 */
export function JsonLd({ datos, nonce }: JsonLdProps) {
  return (
    <script
      type="application/ld+json"
      nonce={nonce}
      dangerouslySetInnerHTML={{ __html: serializarJsonLd(datos) }}
    />
  );
}
