package es.manti.profesionales.domain;

import java.util.Map;

/**
 * Puerto de conteos globales para el panel del backoffice
 * ({@code GET /api/v1/admin/metricas}).
 *
 * <p>Sólo COUNTs baratos: un grupo de conteos por query (GROUP BY), nunca un
 * conteo por fila (sin N+1).</p>
 *
 * <p><b>Esquema compartido, sin imports de otros módulos</b> (mismo criterio
 * que {@code AlertaNotificacionRepository} escribiendo {@code notificaciones_outbox}
 * o el deck de swipes leyendo {@code inmuebles}): los conteos de outbox y
 * solicitudes son del propio módulo (JPQL sobre sus entidades); los de
 * inmuebles, alertas y usuarios se leen con SQL NATIVO sobre sus tablas.
 * ArchUnit vigila que nadie importe el interior de otro módulo — aquí no se
 * importa nada, sólo se nombran tablas. Si una tabla ajena cambia de nombre
 * o de semántica, lo rompe este adaptador y su test, no la compilación de
 * los demás módulos.</p>
 */
public interface MetricasRepository {

    /** Conteo de outbox agrupado por estado (UNA query); estados sin filas, ausentes del mapa. */
    Map<EstadoNotificacion, Long> notificacionesPorEstado();

    /** Conteo de solicitudes agrupado por estado (UNA query); estados sin filas, ausentes del mapa. */
    Map<EstadoSolicitud, Long> solicitudesPorEstado();

    /** Total de filas de {@code inmuebles}, borrados lógicos incluidos. */
    long inmueblesTotales();

    /** Borrados lógicos: {@code eliminado_en} no nulo. */
    long inmueblesEliminados();

    /** Alertas de búsqueda con {@code activa = true}. */
    long alertasActivas();

    /** Total de filas de {@code usuarios}. */
    long usuariosTotales();
}
