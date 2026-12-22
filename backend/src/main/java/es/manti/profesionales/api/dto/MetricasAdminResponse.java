package es.manti.profesionales.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * Métricas globales del sistema para el panel del backoffice
 * ({@code GET /api/v1/admin/metricas}). Cada campo es un COUNT barato; el
 * estado de la API nunca cambia de forma, sólo de valores.
 */
@Schema(description = "Conteos globales del sistema para el panel del backoffice")
public record MetricasAdminResponse(
        @Schema(description = "Notificaciones del outbox en estado PENDIENTE (por entregar)")
        long notificacionesPendientes,
        @Schema(description = "Notificaciones del outbox en estado ENVIADA")
        long notificacionesEnviadas,
        @Schema(description = "Notificaciones del outbox en estado FALLIDA")
        long notificacionesFallidas,
        @Schema(description = "Solicitudes de presupuesto en estado NUEVA")
        long solicitudesNuevas,
        @Schema(description = "Solicitudes de presupuesto en estado CERRADA")
        long solicitudesCerradas,
        @Schema(description = "Alertas de búsqueda activas")
        long alertasActivas,
        @Schema(description = "Total de inmuebles, borrados lógicos incluidos")
        long inmueblesTotales,
        @Schema(description = "Inmuebles borrados lógicamente (eliminado_en no nulo)")
        long inmueblesEliminados,
        @Schema(description = "Total de usuarios registrados")
        long usuariosTotales,
        @Schema(description = "Instante ISO-8601 en que se calcularon los conteos")
        Instant generadoEn) {
}
