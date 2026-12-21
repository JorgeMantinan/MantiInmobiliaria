package es.manti.profesionales.infra.adapter;

import es.manti.profesionales.domain.CanalNotificacion;
import es.manti.profesionales.domain.EstadoNotificacion;
import es.manti.profesionales.domain.NotificacionOutbox;
import es.manti.profesionales.domain.NotificacionOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Adaptador JPA del puerto {@link NotificacionOutboxRepository}.
 *
 * <p>Las dos escrituras de estado son {@code UPDATE} masivos: no hace falta
 * re-cargar la fila ni hay riesgo de pisar campos con una entidad obsoleta en
 * la sesión. Exigen transacción activa, que abre siempre el servicio (nunca el
 * despachador directamente).</p>
 */
@Repository
@RequiredArgsConstructor
public class NotificacionOutboxRepositoryAdapter implements NotificacionOutboxRepository {

    private final NotificacionOutboxJpaRepository jpaRepository;

    @Override
    public NotificacionOutbox guardar(NotificacionOutbox fila) {
        return jpaRepository.save(fila);
    }

    @Override
    public List<NotificacionOutbox> guardarTodas(List<NotificacionOutbox> filas) {
        return jpaRepository.saveAll(filas);
    }

    @Override
    public List<NotificacionOutbox> pendientes(CanalNotificacion canal, int lote, Instant desde,
                                               int topePorOrigen) {
        return jpaRepository.pendientes(canal, EstadoNotificacion.PENDIENTE, desde, topePorOrigen,
                PageRequest.of(0, lote));
    }

    @Override
    public Map<String, Long> enviadasPorOrigen(Instant desde, Collection<String> origenes) {
        return jpaRepository.enviadasPorOrigen(desde, origenes);
    }

    @Override
    public void marcarEnviada(Long id, int intentos) {
        jpaRepository.marcarEnviada(id, EstadoNotificacion.ENVIADA, (short) intentos,
                Instant.now());
    }

    @Override
    public void marcarFalla(Long id, int intentos, String ultimoError, boolean fallida) {
        EstadoNotificacion estado = fallida
                ? EstadoNotificacion.FALLIDA
                : EstadoNotificacion.PENDIENTE;
        jpaRepository.marcarFalla(id, estado, (short) intentos, ultimoError);
    }

    @Override
    public void marcarEspera(Long id, String ultimoError) {
        jpaRepository.marcarEspera(id, ultimoError);
    }

    @Override
    public long enviadasDesde(Instant desde) {
        return jpaRepository.enviadasDesde(desde);
    }

    @Override
    public int purgarTerminadas(int dias) {
        return jpaRepository.purgarTerminadas(dias);
    }
}
