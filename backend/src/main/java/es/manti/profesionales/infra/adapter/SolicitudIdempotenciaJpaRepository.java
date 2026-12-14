package es.manti.profesionales.infra.adapter;

import es.manti.profesionales.domain.SolicitudIdempotencia;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repositorio JPA de las claves de idempotencia (implementación interna del puerto). */
public interface SolicitudIdempotenciaJpaRepository
        extends JpaRepository<SolicitudIdempotencia, String> {

    /**
     * Barrido de caducidad (issue #48): borra las claves gastadas hace más de
     * {@code dias} días. Nativa para usar {@code now()} del servidor (el mismo
     * reloj que escribe {@code creado_en}) y recorrer
     * {@code idx_solicitudes_idempotencia_creado_en}, el índice que la
     * migración V4 creó exactamente para este barrido.
     */
    @Modifying
    @Query(value = "DELETE FROM solicitudes_idempotencia "
            + "WHERE creado_en < now() - make_interval(days => :dias)", nativeQuery = true)
    int purgarAntiguas(@Param("dias") int dias);
}
