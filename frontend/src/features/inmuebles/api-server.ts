/**
 * Acceso a la API de inmuebles DESDE EL SERVIDOR (server components y
 * `generateMetadata`), con caché de datos tipo ISR.
 *
 * Por qué no se reutiliza `lib/api.ts`: ese cliente está pensado para el
 * navegador (cookie de credenciales, Bearer en memoria, refresh en 401) y su
 * `fetch` no fija `next.revalidate`. Aquí las peticiones son anónimas, van a
 * `API_URL_SERVER` (URL interna, p. ej. Vercel → backend por red privada; si
 * no está definida se usa `NEXT_PUBLIC_API_URL`) y se cachean por ruta:
 * 1 h la ficha, 5 min el listado.
 *
 * Nada de esto se ejecuta en `next build`: el root layout fuerza render
 * dinámico (`connection()` por la CSP con nonce, issue #39), así que las
 * páginas sólo se piden en runtime y el build sigue sin depender del backend.
 * Aún así, TODO error se traduce a `ApiError` para que una API caída deje la
 * página en su estado de fallback en vez de tumbar el render.
 */
import { ApiError } from "@/lib/api";
import type { ErrorCampo } from "@/lib/tipos";
import { construirQueryInmuebles, LIMITE_PAGINA } from "./filtros";
import type { FiltrosInmuebles, InmuebleDetalle, PaginaInmuebles } from "./types";

/**
 * Segundos de validez de la caché de datos (ISR) de la FICHA: el anuncio
 * cambia poco y es la página estrella del SEO, así que aguanta una hora.
 */
export const REVALIDATE_FICHA_SEGUNDOS = 3600;

/**
 * Segundos de validez de la caché de datos (ISR) del LISTADO: su primera
 * página alimenta el HTML público y precios, altas y bajas se mueven más a
 * menudo que el detalle; 5 minutos lo mantiene fresco sin golpear la API en
 * cada petición (la ficha se queda en `REVALIDATE_FICHA_SEGUNDOS`).
 */
export const REVALIDATE_LISTADO_SEGUNDOS = 300;

/**
 * Tope de espera de una petición SSR: si la API no contesta, la página
 * degrada (ficha con reintento en el cliente, listado con datos vacíos) en
 * lugar de bloquear el render. Bajo a propósito: el usuario exige primer
 * pintado instantáneo y este tope es lo peor que puede tardar el shell.
 */
const TIMEOUT_MS = 3000;

const BASE = (
  process.env.API_URL_SERVER ??
  process.env.NEXT_PUBLIC_API_URL ??
  "http://localhost:8080"
).replace(/\/+$/, "");

type ProblemDetail = Readonly<{
  type?: string;
  title?: string;
  detail?: string;
  errors?: readonly ErrorCampo[];
}>;

async function errorDesde(respuesta: Response): Promise<ApiError> {
  let problema: ProblemDetail = {};
  try {
    problema = (await respuesta.json()) as ProblemDetail;
  } catch {
    // Cuerpo ausente o no JSON: se mantiene el error genérico con el status.
  }
  return new ApiError(
    respuesta.status,
    problema.title ?? "Error de la API",
    problema.detail ?? `El servidor ha devuelto un error (${respuesta.status}).`,
    problema.errors ?? [],
    problema.type ?? "",
  );
}

/** `GET` tipado a la API con caché ISR (`revalidate`) y errores RFC 9457. */
async function getJson<T>(ruta: string, revalidate: number): Promise<T> {
  let respuesta: Response;
  try {
    respuesta = await fetch(`${BASE}${ruta}`, {
      headers: { Accept: "application/json" },
      next: { revalidate },
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
  } catch {
    // Red caída, timeout o DNS: mismo código (0) que el cliente del navegador.
    throw new ApiError(0, "Error de conexión", "No se ha podido contactar con el servidor.");
  }

  if (!respuesta.ok) {
    throw await errorDesde(respuesta);
  }

  const texto = await respuesta.text();
  if (texto.length === 0) {
    throw new ApiError(0, "Respuesta vacía", "El servidor no ha devuelto datos.");
  }
  try {
    return JSON.parse(texto) as T;
  } catch {
    throw new ApiError(0, "Respuesta inválida", "El servidor ha devuelto un JSON ilegible.");
  }
}

/** `GET /api/v1/inmuebles/{id}` en el servidor; 404 ⇒ `ApiError(404)`. */
export async function obtenerInmuebleServer(id: number): Promise<InmuebleDetalle> {
  return getJson<InmuebleDetalle>(`/api/v1/inmuebles/${id}`, REVALIDATE_FICHA_SEGUNDOS);
}

/** `GET /api/v1/inmuebles` en el servidor: primera página con filtros. */
export async function listarInmueblesServer(
  filtros: FiltrosInmuebles,
  limite: number = LIMITE_PAGINA,
): Promise<PaginaInmuebles> {
  const query = construirQueryInmuebles(filtros, { limit: limite });
  return getJson<PaginaInmuebles>(`/api/v1/inmuebles${query}`, REVALIDATE_LISTADO_SEGUNDOS);
}
