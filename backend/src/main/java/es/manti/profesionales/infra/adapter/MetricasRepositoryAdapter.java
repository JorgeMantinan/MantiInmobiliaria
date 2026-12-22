package es.manti.profesionales.infra.adapter;

import es.manti.profesionales.domain.EstadoNotificacion;
import es.manti.profesionales.domain.EstadoSolicitud;
import es.manti.profesionales.domain.MetricasRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Adaptador del puerto {@link MetricasRepository}.
 *
 * <p><b>Esquema compartido, sin imports de otros módulos</b> (mismo criterio
 * que {@code AlertaNotificacionAdapter} sobre {@code notificaciones_outbox}):
 * los conteos de inmuebles, alertas y usuarios se leen con SQL NATIVO sobre
 * sus tablas; jamás se importa una clase ajena. Los del propio módulo (outbox
 * y solicitudes) van por sus repositorios JPA con GROUP BY: UNA query por
 * grupo de conteos, sin N+1.</p>
 *
 * <p>Sin migración: cada COUNT es una consulta de una sola tabla sobre un
 * dataset pequeño y de acceso ADMIN puntual. El conteo de alertas se apoya en
 * el índice parcial {@code idx_alertas_busqueda_activas (WHERE activa)}; si
 * alguna tabla crece hasta que un COUNT se note, el índice a añadir se
 * documenta en el PR correspondiente.</p>
 */
@Repository
@RequiredArgsConstructor
public class MetricasRepositoryAdapter implements MetricasRepository {

    private final NotificacionOutboxJpaRepository outbox;
    private final SolicitudJpaRepository solicitudes;
    private final EntityManager entityManager;

    @Override
    public Map<EstadoNotificacion, Long> notificacionesPorEstado() {
        return aMapaNotificaciones(outbox.contarPorEstado());
    }

    @Override
    public Map<EstadoSolicitud, Long> solicitudesPorEstado() {
        return aMapaSolicitudes(solicitudes.contarPorEstado());
    }

    /** Filas {@code [estado, conteo]} → mapa por enum (los ausentes no entran). */
    private static Map<EstadoNotificacion, Long> aMapaNotificaciones(List<Object[]> filas) {
        Map<EstadoNotificacion, Long> mapa = new EnumMap<>(EstadoNotificacion.class);
        for (Object[] fila : filas) {
            mapa.put((EstadoNotificacion) fila[0], (Long) fila[1]);
        }
        return mapa;
    }

    /** Filas {@code [estado, conteo]} → mapa por enum (los ausentes no entran). */
    private static Map<EstadoSolicitud, Long> aMapaSolicitudes(List<Object[]> filas) {
        Map<EstadoSolicitud, Long> mapa = new EnumMap<>(EstadoSolicitud.class);
        for (Object[] fila : filas) {
            mapa.put((EstadoSolicitud) fila[0], (Long) fila[1]);
        }
        return mapa;
    }

    @Override
    public long inmueblesTotales() {
        return contar("SELECT COUNT(*) FROM inmuebles");
    }

    @Override
    public long inmueblesEliminados() {
        // COUNT(col) sólo cuenta no-NULL: eliminado_en no nulo = soft-delete.
        return contar("SELECT COUNT(eliminado_en) FROM inmuebles");
    }

    @Override
    public long alertasActivas() {
        return contar("SELECT COUNT(*) FROM alertas_busqueda WHERE activa = true");
    }

    @Override
    public long usuariosTotales() {
        return contar("SELECT COUNT(*) FROM usuarios");
    }

    /**
     * Único punto de ejecución de SQL nativo del adaptador: sólo recibe los
     * literales de esta clase (nunca entrada externa, sin concatenación).
     */
    private long contar(String sql) {
        Number total = (Number) entityManager.createNativeQuery(sql).getSingleResult();
        return total.longValue();
    }
}
