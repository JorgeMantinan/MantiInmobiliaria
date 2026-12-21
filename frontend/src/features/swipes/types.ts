/**
 * Tipos del feature de swipes, ajustados EXACTOS al contrato fijado con el
 * backend (`POST /api/v1/swipes`, `GET /swipes/deck`, `GET|DELETE
 * /swipes/favoritos`). El envelope es el `CursorPage` compartido de todos los
 * listados: `{ content, page, totalElements, totalPages, nextCursor }`.
 */
import type { InmuebleResumen } from '@/features/inmuebles/types';

/** Decisión de un swipe: me gusta (favorito) o descartar. */
export type DecisionSwipe = 'LIKE' | 'NOPE';

/** Página por cursor del deck y de favoritos (`CursorPage` del backend). */
export type PaginaSwipes = Readonly<{
  content: readonly InmuebleResumen[];
  /** Índice de la página actual, empezando en 0 (issue #19). */
  page: number;
  /** Sólo en la primera página; null en las siguientes (sin COUNT por salto). */
  totalElements: number | null;
  /** `ceil(totalElements / limit)`; null cuando no se conoce el total. */
  totalPages: number | null;
  nextCursor: string | null;
}>;
