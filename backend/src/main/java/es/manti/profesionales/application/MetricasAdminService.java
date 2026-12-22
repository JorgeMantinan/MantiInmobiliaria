package es.manti.profesionales.application;

import es.manti.profesionales.domain.EstadoNotificacion;
import es.manti.profesionales.domain.EstadoSolicitud;
import es.manti.profesionales.domain.MetricasRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;

/**
 * Métricas globales para el panel del backoffice (rol ADMIN en el
 * controller): todos los conteos en UNA transacción de sólo lectura, cada
 * grupo de conteos en una query barata (sin N+1). Los estados sin filas se
 * leen en 0, así el contrato de la API siempre trae todos los campos.
 */
@Service
@RequiredArgsConstructor
public class MetricasAdminService {

    private final MetricasRepository metricas;

    @Transactional(readOnly = true)
    public MetricasResumen obtener() {
        Map<EstadoNotificacion, Long> notificaciones = metricas.notificacionesPorEstado();
        Map<EstadoSolicitud, Long> solicitudes = metricas.solicitudesPorEstado();
        return new MetricasResumen(
                notificaciones.getOrDefault(EstadoNotificacion.PENDIENTE, 0L),
                notificaciones.getOrDefault(EstadoNotificacion.ENVIADA, 0L),
                notificaciones.getOrDefault(EstadoNotificacion.FALLIDA, 0L),
                solicitudes.getOrDefault(EstadoSolicitud.NUEVA, 0L),
                solicitudes.getOrDefault(EstadoSolicitud.CERRADA, 0L),
                metricas.alertasActivas(),
                metricas.inmueblesTotales(),
                metricas.inmueblesEliminados(),
                metricas.usuariosTotales(),
                Instant.now());
    }
}
