/**
 * Tipos del backoffice, derivados EXACTOS de los DTO Java de los módulos
 * `profesionales` (`ProfesionalAdminResponse`, `ProfesionalEstadoResponse` y
 * `SolicitudAdminResponse`) e `inmuebles` (`InmuebleRequest`,
 * `InmuebleAdminSummary` y `CursorPage`).
 */
import type {
  EstadoInmueble,
  InmuebleResumen,
  TipoInmueble,
  TipoMedia,
} from '@/features/inmuebles/types';

/**
 * Filtros enlazables del listado admin de inmuebles (issues #21 y #79):
 * subconjunto de la URL que entiende `GET /api/v1/admin/inmuebles`.
 */
export type FiltrosAdmin = Readonly<{
  estado?: EstadoInmueble;
  municipio?: string;
  destacado?: boolean;
  /** Incluye también los borrados lógicos (auditoría de borrados). */
  incluyeEliminados?: boolean;
}>;

/**
 * `InmuebleAdminSummary` del backend: el resumen público (`InmuebleResumen`)
 * MÁS `eliminadoEn`, el campo que hace auditable el soft-delete y que la API
 * pública jamás expone (issues #21 y #79).
 */
export type InmuebleAdminResumen = InmuebleResumen &
  Readonly<{
    /** Fecha del borrado lógico (ISO-8601); null si sigue vigente. */
    eliminadoEn: string | null;
  }>;

/**
 * `CursorPage<T>` del backend (issues #19 y #150): página OFFSET de un
 * listado del backoffice. `nextCursor` es SIEMPRE null aquí (el cursor es
 * de los listados públicos).
 */
export type PaginaAdmin<T> = Readonly<{
  content: readonly T[];
  /** Índice de la página (0-based) devuelta por el backend. */
  page: number;
  /** Total de filas del filtro: SIEMPRE presente en el listado admin. */
  totalElements: number;
  /** `ceil(totalElements / size)`. */
  totalPages: number | null;
  /** Siempre null: el backoffice pagina por OFFSET, no por cursor. */
  nextCursor: string | null;
}>;

/** `CursorPage<InmuebleAdminSummary>`: página OFFSET del listado admin. */
export type PaginaAdminInmuebles = PaginaAdmin<InmuebleAdminResumen>;

/**
 * `InmuebleRequest` del backend (POST/PUT de `/api/v1/admin/inmuebles`).
 * Los opcionales vacíos se envían `null` (el DTO los admite); `destacado`
 * siempre lleva valor porque el formulario expone el checkbox.
 * NOTA: `codigoIne` NO viaja en el request (el backend lo rellena por
 * backfill/importación del MIVAU, nunca lo acepta en la API de escritura).
 */
export type InmuebleEnvio = Readonly<{
  titulo: string;
  descripcion: string | null;
  precio: number;
  superficieM2: number | null;
  habitaciones: number | null;
  banios: number | null;
  tipo: TipoInmueble;
  estado: EstadoInmueble;
  direccion: string;
  codigoPostal: string | null;
  municipio: string;
  provincia: string;
  lat: number;
  lng: number;
  imagenUrl: string | null;
  destacado: boolean;
}>;

/**
 * `POST /api/v1/admin/inmuebles/{id}/media` (`MediaRequest`): alta de una fila
 * de galería. La `ruta` DEBE empezar por `/media/` (validado también en el
 * cliente); `orden` y `titulo` los asigna el backend si no viajan.
 */
export type MediaEnvio = Readonly<{
  tipo: TipoMedia;
  ruta: string;
  orden?: number;
  titulo?: string | null;
}>;

/** `PATCH /api/v1/admin/inmuebles/{id}/media/{mediaId}`: sólo campos editables. */
export type MediaEdicion = Readonly<{
  orden?: number;
  titulo?: string | null;
}>;

/** Estados del alta de un profesional (`EstadoProfesional` del backend). */
export type EstadoProfesional = 'PENDIENTE' | 'ACTIVO' | 'RECHAZADO';

/** Estados que admite el PATCH de moderación (el backend rechaza `PENDIENTE`). */
export type EstadoModeracion = Exclude<EstadoProfesional, 'PENDIENTE'>;

/** Pestañas del filtro por estado, en el orden en que se muestran. */
export const ESTADOS_PROFESIONAL: readonly EstadoProfesional[] = [
  'PENDIENTE',
  'ACTIVO',
  'RECHAZADO',
];

export type ProfesionalAdmin = Readonly<{
  id: number;
  nombre: string;
  email: string;
  telefono: string;
  municipio: string;
  /** Slugs de gremio ordenados alfabéticamente por el mapper. */
  gremios: readonly string[];
  estado: EstadoProfesional;
  creadoEn: string;
}>;

/** `{id, estado}` que devuelve `PATCH /api/v1/admin/profesionales/{id}`. */
export type EstadoProfesionalRespuesta = Readonly<{ id: number; estado: string }>;

export type SolicitudAdmin = Readonly<{
  id: number;
  nombreContacto: string;
  emailContacto: string;
  telefono: string;
  municipio: string;
  descripcion: string;
  /** `NUEVA`/`CERRADA` en el MVP; se deja `string` por compatibilidad. */
  estado: string;
  gremios: readonly string[];
  creadoEn: string;
}>;

/**
 * `MetricasAdminResponse` del backend (`GET /api/v1/admin/metricas`):
 * conteos globales del sistema para el panel del backoffice. Cada campo es un
 * COUNT barato; `generadoEn` es el instante ISO-8601 del cómputo.
 */
export type MetricasAdmin = Readonly<{
  notificacionesPendientes: number;
  notificacionesEnviadas: number;
  notificacionesFallidas: number;
  solicitudesNuevas: number;
  solicitudesCerradas: number;
  alertasActivas: number;
  inmueblesTotales: number;
  inmueblesEliminados: number;
  usuariosTotales: number;
  generadoEn: string;
}>;

/** Guard de lectura de la query `?estado=` (cualquier otro valor ⇒ pestaña por defecto). */
export function esEstadoProfesional(valor: string | null | undefined): valor is EstadoProfesional {
  return ESTADOS_PROFESIONAL.includes(valor as EstadoProfesional);
}
