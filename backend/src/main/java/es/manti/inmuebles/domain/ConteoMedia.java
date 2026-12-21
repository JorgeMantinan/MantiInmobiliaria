package es.manti.inmuebles.domain;

/**
 * Fila del GROUP BY que cuenta los elementos de la galería de varios inmuebles
 * en UNA sola query (sin N+1 en el listado).
 *
 * @param inmuebleId identificador del inmueble
 * @param total      nº de filas de {@code inmueble_media} de ese inmueble
 */
public record ConteoMedia(Long inmuebleId, Long total) {
}
