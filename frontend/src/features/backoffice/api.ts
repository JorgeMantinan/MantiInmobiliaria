/**
 * Endpoints del backoffice vía `lib/api.ts` (base URL, cookie de credenciales
 * y Bearer de la sesión ADMIN). Rutas EXACTAS del contrato de los módulos
 * `profesionales` (`AdminProfesionalController` y `AdminSolicitudController`)
 * e `inmuebles` (`AdminInmuebleController`).
 *
 * TODOS los listados del backoffice usan el envelope compartido
 * `CursorPage` (`{content, page, totalElements, totalPages, nextCursor}`)
 * con paginación OFFSET `page`/`size` (issues #19, #21, #79 y #150): los
 * totales viajan siempre y `nextCursor` es siempre null. El listado de
 * inmuebles es además el endpoint ADMIN `GET /api/v1/admin/inmuebles`, que
 * añade el filtro `incluyeEliminados` para auditar el soft-delete.
 */
import { apiFetch } from '@/lib/api';
import { LIMITE_PAGINA } from '@/features/inmuebles/filtros';
import type { InmuebleDetalle, MediaInmueble } from '@/features/inmuebles/types';
import type {
  EstadoModeracion,
  EstadoProfesional,
  EstadoProfesionalRespuesta,
  FiltrosAdmin,
  InmuebleEnvio,
  MediaEdicion,
  MediaEnvio,
  MetricasAdmin,
  PaginaAdmin,
  PaginaAdminInmuebles,
  ProfesionalAdmin,
  SolicitudAdmin,
} from './types';

const RUTAS = {
  profesionales: '/api/v1/admin/profesionales',
  solicitudes: '/api/v1/admin/solicitudes',
  inmuebles: '/api/v1/admin/inmuebles',
  metricas: '/api/v1/admin/metricas',
} as const;

/**
 * `GET /api/v1/admin/metricas` — 200 `MetricasAdminResponse` (conteos
 * globales del sistema); 401 sin token, 403 sin rol ADMIN.
 */
export function obtenerMetricas(): Promise<MetricasAdmin> {
  return apiFetch<MetricasAdmin>(RUTAS.metricas);
}

/**
 * `GET /api/v1/admin/profesionales[?estado=…&page=&size=]` — 200
 * `CursorPage<ProfesionalAdmin>` (OFFSET, totales siempre, `nextCursor`
 * null); 400/401/403.
 */
export function listarProfesionales(
  estado?: EstadoProfesional,
  page = 0,
  size: number = LIMITE_PAGINA,
): Promise<PaginaAdmin<ProfesionalAdmin>> {
  const params = new URLSearchParams();
  if (estado !== undefined) params.set('estado', estado);
  params.set('page', String(page));
  params.set('size', String(size));
  return apiFetch<PaginaAdmin<ProfesionalAdmin>>(
    `${RUTAS.profesionales}?${params.toString()}`,
  );
}

/** `PATCH /api/v1/admin/profesionales/{id}` body `{estado}` — 200 `{id, estado}`; 400/404/401/403. */
export function cambiarEstadoProfesional(
  id: number,
  estado: EstadoModeracion,
): Promise<EstadoProfesionalRespuesta> {
  return apiFetch<EstadoProfesionalRespuesta>(`${RUTAS.profesionales}/${id}`, {
    method: 'PATCH',
    body: { estado },
  });
}

/**
 * `GET /api/v1/admin/solicitudes[?page=&size=]` — 200
 * `CursorPage<SolicitudAdmin>` (OFFSET, totales siempre, `nextCursor` null);
 * 401/403.
 */
export function listarSolicitudes(
  page = 0,
  size: number = LIMITE_PAGINA,
): Promise<PaginaAdmin<SolicitudAdmin>> {
  const params = new URLSearchParams();
  params.set('page', String(page));
  params.set('size', String(size));
  return apiFetch<PaginaAdmin<SolicitudAdmin>>(`${RUTAS.solicitudes}?${params.toString()}`);
}

/** `POST /api/v1/admin/inmuebles` — 201 `InmuebleResponse`; 400/401/403. */
export function crearInmueble(datos: InmuebleEnvio): Promise<InmuebleDetalle> {
  return apiFetch<InmuebleDetalle>(RUTAS.inmuebles, { method: 'POST', body: datos });
}

/** `PUT /api/v1/admin/inmuebles/{id}` — 200; 400/401/403/404/409 (ya eliminado). */
export function actualizarInmueble(id: number, datos: InmuebleEnvio): Promise<InmuebleDetalle> {
  return apiFetch<InmuebleDetalle>(`${RUTAS.inmuebles}/${id}`, { method: 'PUT', body: datos });
}

/** `DELETE /api/v1/admin/inmuebles/{id}` — 204 soft-delete; 401/403/404/409. */
export function eliminarInmueble(id: number): Promise<void> {
  return apiFetch<void>(`${RUTAS.inmuebles}/${id}`, { method: 'DELETE' });
}

/**
 * `GET /api/v1/admin/inmuebles` — página OFFSET del listado admin con totales
 * siempre presentes (issues #21 y #79); 400 (municipio > 120)/401/403.
 *
 * `incluyeEliminados` añade las filas borradas lógicamente con su
 * `eliminadoEn`: sin él sólo se ven los vigentes (como el endpoint público).
 */
export function listarInmueblesAdmin(
  filtros: FiltrosAdmin = {},
  page = 0,
  size: number = LIMITE_PAGINA,
): Promise<PaginaAdminInmuebles> {
  const params = new URLSearchParams();
  if (filtros.estado) params.set('estado', filtros.estado);
  if (filtros.municipio) params.set('municipio', filtros.municipio);
  if (filtros.destacado !== undefined) params.set('destacado', String(filtros.destacado));
  if (filtros.incluyeEliminados) params.set('incluyeEliminados', 'true');
  params.set('page', String(page));
  params.set('size', String(size));
  return apiFetch<PaginaAdminInmuebles>(`${RUTAS.inmuebles}?${params.toString()}`);
}

// ---------------------------------------------------------------------------
// Galería de fotos y vídeo (issue #19)
// ---------------------------------------------------------------------------

function rutaMedia(idInmueble: number): string {
  return `${RUTAS.inmuebles}/${idInmueble}/media`;
}

/** `POST …/media` — 201 fila creada; la `ruta` debe empezar por `/media/`. */
export function añadirMedia(idInmueble: number, datos: MediaEnvio): Promise<MediaInmueble> {
  return apiFetch<MediaInmueble>(rutaMedia(idInmueble), { method: 'POST', body: datos });
}

/** `PATCH …/media/{mediaId}` — 200 fila actualizada; 400/401/403/404. */
export function actualizarMedia(
  idInmueble: number,
  mediaId: number,
  datos: MediaEdicion,
): Promise<MediaInmueble> {
  return apiFetch<MediaInmueble>(`${rutaMedia(idInmueble)}/${mediaId}`, {
    method: 'PATCH',
    body: datos,
  });
}

/** `DELETE …/media/{mediaId}` — 204; 401/403/404. */
export function eliminarMedia(idInmueble: number, mediaId: number): Promise<void> {
  return apiFetch<void>(`${rutaMedia(idInmueble)}/${mediaId}`, { method: 'DELETE' });
}

/**
 * `POST …/media/upload` — multipart con el campo `file` (webp/jpg/png/mp4/webm,
 * hasta 512 MB) y los opcionales `titulo`/`orden` — devuelve la fila creada.
 */
export function subirMedia(
  idInmueble: number,
  archivo: File,
  extras: Readonly<{ titulo?: string; orden?: number }> = {},
): Promise<MediaInmueble> {
  const formData = new FormData();
  formData.append('file', archivo);
  if (extras.titulo !== undefined && extras.titulo !== '') {
    formData.append('titulo', extras.titulo);
  }
  if (extras.orden !== undefined) {
    formData.append('orden', String(extras.orden));
  }
  return apiFetch<MediaInmueble>(`${rutaMedia(idInmueble)}/upload`, {
    method: 'POST',
    formData,
  });
}
