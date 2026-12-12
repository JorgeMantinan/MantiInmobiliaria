package es.manti.inmuebles.infra.adapter;

import es.manti.inmuebles.domain.ConteoMedia;
import es.manti.inmuebles.domain.InmuebleMedia;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Repositorio JPA de {@code inmueble_media} (migración V14).
 *
 * <p>La galería de la ficha se lee completa por inmueble con el índice
 * {@code idx_inmueble_media_inmueble (inmueble_id, orden)}; el recuento del
 * listado es UNA query con {@code GROUP BY inmueble_id} acotada a los ids de la
 * página — nunca un COUNT por fila (skill consultas-eficientes).</p>
 */
public interface InmuebleMediaJpaRepository extends JpaRepository<InmuebleMedia, Long> {

    List<InmuebleMedia> findByInmuebleIdOrderByOrdenAsc(Long inmuebleId);

    Optional<InmuebleMedia> findByInmuebleIdAndId(Long inmuebleId, Long id);

    @Query("SELECT MAX(m.orden) FROM InmuebleMedia m WHERE m.inmuebleId = :inmuebleId")
    Short maximoOrden(@Param("inmuebleId") Long inmuebleId);

    @Query("""
            SELECT new es.manti.inmuebles.domain.ConteoMedia(m.inmuebleId, COUNT(m))
            FROM InmuebleMedia m
            WHERE m.inmuebleId IN :ids
            GROUP BY m.inmuebleId
            """)
    List<ConteoMedia> contarPorInmueble(@Param("ids") List<Long> ids);
}
