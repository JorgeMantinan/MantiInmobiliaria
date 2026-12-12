package es.manti.inmuebles.application;

import es.manti.inmuebles.domain.InmuebleResumen;

import java.util.List;
import java.util.Map;

/**
 * Resultado del listado público, en el envelope de la API
 * ({@code content + nextCursor + totalElements}).
 *
 * @param totalElements total del filtro sólo en la PRIMERA página (sin cursor);
 *                      null en páginas siguientes para no pagar un COUNT en
 *                      cada salto del feed (skill consultas-eficientes)
 * @param fotos         nº de elementos de la galería ({@code inmueble_media}) de
 *                      cada inmueble de la PÁGINA, resuelto con UNA query
 *                      agrupada; los ids sin galería no aparecen en el mapa y el
 *                      mapper pinta 0. Vacío si la página lo está.
 */
public record ListadoInmuebles(List<InmuebleResumen> contenido, String cursorSiguiente,
                               Long totalElements, Map<Long, Integer> fotos) {
}
