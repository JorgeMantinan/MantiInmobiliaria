package es.manti.inmuebles.domain;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Puerto de persistencia de la galería multimedia de inmuebles
 * ({@code inmueble_media}). Implementado en infra por Spring Data JPA, con el
 * mismo patrón que {@link InmuebleRepository}.
 */
public interface InmuebleMediaRepository {

    /** Galería de un inmueble ordenada por {@code orden} (la lectura de la ficha). */
    List<InmuebleMedia> listarPorInmueble(Long inmuebleId);

    /**
     * Media por su clave compuesta: sólo si pertenece al inmueble indicado.
     * Devolver 404 ante un {@code mediaId} ajeno evita que un ADMIN manipule la
     * galería de otro inmueble adivinando ids (owner-scoped, patrón del repo).
     */
    Optional<InmuebleMedia> porInmuebleYId(Long inmuebleId, Long mediaId);

    InmuebleMedia guardar(InmuebleMedia media);

    void eliminar(InmuebleMedia media);

    /** Mayor {@code orden} del inmueble; {@code 0} si la galería está vacía. */
    Short maximoOrden(Long inmuebleId);

    /**
     * Nº de elementos de la galería de CADA inmueble de la página, en UNA sola
     * query agrupada ({@code GROUP BY inmueble_id}) — el listado pinta
     * {@code totalFotos} sin N+1 (skill consultas-eficientes).
     *
     * @param inmuebleIds ids de la página (no vacía)
     * @return mapa id → nº de filas; los inmuebles sin galería no aparecen
     */
    Map<Long, Integer> contarPorInmueble(List<Long> inmuebleIds);
}
