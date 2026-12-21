package es.manti.inmuebles.application;

import es.manti.inmuebles.domain.InmuebleAdminResumen;

import java.util.List;
import java.util.Map;

/**
 * Resultado del listado del backoffice, ya en el envelope {@code CursorPage}
 * de la API (issues #21 y #79): sin cursor —el backoffice pagina por OFFSET—
 * así que {@code nextCursor} se queda en null.
 *
 * @param filas         filas de la página (proyección ligera, nunca entidades)
 * @param pagina        índice (0-based) de ESTA página
 * @param totalElements total de filas que cumplen el filtro (siempre presente:
 *                      el COUNT del backoffice es barato y el auditor lo necesita)
 * @param totalPaginas  {@code ceil(totalElements / tamaño)}
 * @param fotos         nº de elementos de la galería de cada inmueble de la
 *                      PÁGINA (UNA query agrupada, sin N+1); vacío si la página
 *                      lo está
 */
public record ListadoAdminInmuebles(
        List<InmuebleAdminResumen> filas,
        int pagina,
        long totalElements,
        Long totalPaginas,
        Map<Long, Integer> fotos) {
}
