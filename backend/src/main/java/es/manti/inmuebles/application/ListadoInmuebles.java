package es.manti.inmuebles.application;

import es.manti.inmuebles.domain.InmuebleResumen;

import java.util.List;
import java.util.Map;

/**
 * Resultado del listado público, ya en el envelope de la API
 * ({@code content + page + totalElements + totalPages + nextCursor}).
 *
 * @param pagina        índice (0-based) de ESTA página; el del cursor lo trae el
 *                      propio cursor, así el envelope puede devolverlo (issue #19)
 * @param totalElements total del filtro sólo en la PRIMERA página (sin cursor);
 *                      null en páginas siguientes para no pagar un COUNT en
 *                      cada salto del feed (skill consultas-eficientes)
 * @param totalPaginas  {@code ceil(totalElements / límite)} cuando se conoce el
 *                      total; null en las páginas siguientes
 * @param fotos         nº de elementos de la galería ({@code inmueble_media}) de
 *                      cada inmueble de la PÁGINA, resuelto con UNA query
 *                      agrupada; los ids sin galería no aparecen en el mapa y el
 *                      mapper pinta 0. Vacío si la página lo está.
 */
public record ListadoInmuebles(List<InmuebleResumen> contenido, int pagina,
                               String cursorSiguiente, Long totalElements,
                               Long totalPaginas, Map<Long, Integer> fotos) {
}
