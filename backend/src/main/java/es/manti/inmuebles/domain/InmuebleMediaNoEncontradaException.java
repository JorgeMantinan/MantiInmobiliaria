package es.manti.inmuebles.domain;

/**
 * Elemento de la galería inexistente o de OTRO inmueble: 404 con el patrón
 * owner-scoped del backoffice (nunca 403 — no se revela la existencia de un
 * {@code mediaId} ajeno).
 */
public class InmuebleMediaNoEncontradaException extends RuntimeException {

    public InmuebleMediaNoEncontradaException(Long inmuebleId, Long mediaId) {
        super("Media " + mediaId + " del inmueble " + inmuebleId + " inexistente");
    }
}
