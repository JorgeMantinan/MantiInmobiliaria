package es.manti.inmuebles.infra.adapter;

import es.manti.inmuebles.domain.AlertaBusqueda;
import es.manti.inmuebles.domain.AlertaBusquedaRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

/** Adaptador JPA del puerto {@link AlertaBusquedaRepository}. */
@Repository
@RequiredArgsConstructor
public class AlertaBusquedaRepositoryAdapter implements AlertaBusquedaRepository {

    private final AlertaBusquedaJpaRepository jpaRepository;

    /** Mismo EntityManager (y MISMA transacción) que los JPA repositories. */
    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public List<AlertaBusqueda> porUsuario(Long usuarioId) {
        return jpaRepository.findByUsuarioIdOrderByCreadoEnDesc(usuarioId);
    }

    @Override
    public Optional<AlertaBusqueda> porIdYUsuario(Long id, Long usuarioId) {
        return jpaRepository.findByIdAndUsuarioId(id, usuarioId);
    }

    @Override
    public long cuantasPorUsuario(Long usuarioId) {
        return jpaRepository.countByUsuarioId(usuarioId);
    }

    @Override
    public void bloquearLimiteDeUsuario(Long usuarioId) {
        // pg_advisory_xact_lock devuelve void: se le pide el clásico
        // "IS NOT NULL" para que la query devuelva un booleano legible por
        // JDBC en vez de una columna void que el driver no sabe leer.
        // hashtextextended da una clave de 64 bits con el namespace del
        // usuario, para no chocar con los advisory locks de otros módulos.
        entityManager.createNativeQuery(
                        "SELECT pg_advisory_xact_lock(hashtextextended(:clave, 0)) IS NOT NULL")
                .setParameter("clave", "inmuebles:alerta:techo:" + usuarioId)
                .getSingleResult();
    }

    @Override
    public OptionalLong minimaMarcaActiva() {
        Long minima = jpaRepository.minimaMarcaActiva();
        return minima == null ? OptionalLong.empty() : OptionalLong.of(minima);
    }

    @Override
    public List<AlertaBusqueda> activasDesde(long desdeId, int limite) {
        return jpaRepository.activasDesde(desdeId, PageRequest.of(0, limite));
    }

    @Override
    public AlertaBusqueda guardar(AlertaBusqueda alerta) {
        return jpaRepository.save(alerta);
    }

    @Override
    public void eliminar(AlertaBusqueda alerta) {
        jpaRepository.delete(alerta);
    }
}
