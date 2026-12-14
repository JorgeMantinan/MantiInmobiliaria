package es.manti.profesionales.infra.adapter;

import es.manti.profesionales.domain.SolicitudIdempotencia;
import es.manti.profesionales.domain.SolicitudIdempotenciaRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** Adaptador JPA del puerto {@link SolicitudIdempotenciaRepository}. */
@Repository
@RequiredArgsConstructor
public class SolicitudIdempotenciaRepositoryAdapter implements SolicitudIdempotenciaRepository {

    private final SolicitudIdempotenciaJpaRepository jpaRepository;

    /**
     * INSERT directo vía JPA: la clave tiene id asignado, así que
     * {@code save()} la trataría como fila EXISTENTE y haría un UPDATE
     * silencioso si la fila ya está (carrera perdida sin rastro). Con
     * {@link EntityManager#persist} la PK choca de verdad y sale
     * {@code DataIntegrityViolationException}, que el servicio convierte en
     * replay (issue #48).
     */
    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public Optional<SolicitudIdempotencia> porClave(String clave) {
        return jpaRepository.findById(clave);
    }

    @Override
    public SolicitudIdempotencia guardar(SolicitudIdempotencia registro) {
        entityManager.persist(registro);
        return registro;
    }

    @Override
    public int purgarAntiguas(int dias) {
        return jpaRepository.purgarAntiguas(dias);
    }
}
