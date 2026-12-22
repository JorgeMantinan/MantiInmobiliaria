package es.manti.profesionales.application;

import java.time.Instant;

/**
 * Conteos globales del sistema para el panel del backoffice, ya montados en
 * el orden del contrato de la API (mismo motivo que
 * {@link SolicitudResumen}: la capa {@code application} nunca ve un DTO de
 * {@code api}, sólo esta proyección).
 *
 * <p>Cada campo es un COUNT barato (una query por conteo agrupado, sin
 * N+1); los estados sin filas llegan en 0.</p>
 *
 * @param notificacionesPendientes outbox en {@code PENDIENTE} (por entregar)
 * @param notificacionesEnviadas   outbox en {@code ENVIADA}
 * @param notificacionesFallidas   outbox en {@code FALLIDA}
 * @param solicitudesNuevas        solicitudes en {@code NUEVA}
 * @param solicitudesCerradas      solicitudes en {@code CERRADA}
 * @param alertasActivas           alertas de búsqueda con {@code activa = true}
 * @param inmueblesTotales         todas las filas de {@code inmuebles}, borrados incluidos
 * @param inmueblesEliminados      soft-delete: {@code eliminado_en} no nulo
 * @param usuariosTotales          todas las filas de {@code usuarios}
 * @param generadoEn               instante del cómputo (ISO-8601)
 */
public record MetricasResumen(
        long notificacionesPendientes,
        long notificacionesEnviadas,
        long notificacionesFallidas,
        long solicitudesNuevas,
        long solicitudesCerradas,
        long alertasActivas,
        long inmueblesTotales,
        long inmueblesEliminados,
        long usuariosTotales,
        Instant generadoEn) {
}
