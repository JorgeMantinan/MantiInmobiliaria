package es.manti.profesionales.infra.adapter;

import es.manti.profesionales.domain.Solicitud;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/** Repositorio JPA de solicitudes (implementación interna del puerto). */
public interface SolicitudJpaRepository extends JpaRepository<Solicitud, Long> {

    /**
     * Página del listado del backoffice: {@code creado_en DESC, id DESC} como
     * orden TOTAL para que el OFFSET sea estable entre páginas (issue #150).
     */
    @Query("SELECT s FROM Solicitud s ORDER BY s.creadoEn DESC, s.id DESC")
    List<Solicitud> pagina(Pageable pageable);

    /** (id, slug) de los gremios pedidos por esas solicitudes en UNA sola query. */
    @Query("""
            SELECT s.id, g.slug FROM Solicitud s
            JOIN s.gremios g
            WHERE s.id IN :ids
            """)
    List<Object[]> slugsDeGremios(@Param("ids") Collection<Long> ids);

    /**
     * Conteo por estado para el panel del backoffice (UNA query, sin N+1):
     * filas {@code [estado, conteo]} — el {@code Map} directo NO vale, Spring
     * Data lo trata como resultado único y con varios estados la query ronda
     * el {@code singleResult}. Los estados sin filas no aparecen; el servicio
     * los lee en 0.
     */
    @Query("SELECT s.estado, COUNT(s) FROM Solicitud s GROUP BY s.estado")
    List<Object[]> contarPorEstado();
}
