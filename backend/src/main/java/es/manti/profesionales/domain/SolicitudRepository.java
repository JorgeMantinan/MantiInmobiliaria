package es.manti.profesionales.domain;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Puerto de persistencia de solicitudes de servicio.
 */
public interface SolicitudRepository {

    Solicitud guardar(Solicitud solicitud);

    /** La solicitud con ese id, si existe (replay de una clave de idempotencia). */
    Optional<Solicitud> porId(Long id);

    /**
     * Página del listado del backoffice (OFFSET), más recientes primero. El
     * servicio acota {@code pagina >= 0} y {@code tamano} en 1..100 (issue #150).
     */
    List<Solicitud> pagina(int pagina, int tamano);

    /** Total de solicitudes (para el envelope del backoffice). */
    long contar();

    /**
     * Slugs de los gremios pedidos por cada solicitud, en UNA sola query
     * (anti-N+1 para el listado del backoffice).
     */
    Map<Long, List<String>> slugsDeGremios(Collection<Long> solicitudIds);
}
