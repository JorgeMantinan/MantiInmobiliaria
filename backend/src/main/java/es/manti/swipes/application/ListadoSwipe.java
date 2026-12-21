package es.manti.swipes.application;

import es.manti.swipes.domain.InmuebleSwipeResumen;

import java.util.List;

/**
 * Resultado paginado del deck o de favoritos, ya en el envelope de la API
 * ({@code content + page + totalElements + totalPages + nextCursor}).
 *
 * @param contenido      filas de la página (proyección ligera, nunca entidades)
 * @param pagina         índice (0-based) de ESTA página; lo trae el cursor para
 *                       que el envelope pueda devolverlo (issue #19)
 * @param cursorSiguiente cursor opaco para la página siguiente; null si no hay más
 * @param totalElements  total SÓLO en la primera página (sin cursor): en las
 *                       siguientes es null para no pagar un COUNT en cada salto
 *                       del feed (skill consultas-eficientes)
 * @param totalPaginas   {@code ceil(totalElements / límite)} cuando se conoce el
 *                       total; null en las páginas siguientes
 */
public record ListadoSwipe(
        List<InmuebleSwipeResumen> contenido,
        int pagina,
        String cursorSiguiente,
        Long totalElements,
        Long totalPaginas) {
}
