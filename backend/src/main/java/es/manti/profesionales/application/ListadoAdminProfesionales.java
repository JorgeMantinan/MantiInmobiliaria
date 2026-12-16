package es.manti.profesionales.application;

import java.util.List;

/**
 * Resultado del listado del backoffice de profesionales, ya preparado para el
 * envelope {@code CursorPage} de la API (issue #150): sin cursor —el
 * backoffice pagina por OFFSET— así que {@code nextCursor} se queda en null.
 *
 * @param filas         filas de la página (proyección ligera, nunca entidades)
 * @param pagina        índice (0-based) de ESTA página
 * @param totalElements total de filas que cumplen el filtro (siempre presente:
 *                      el COUNT del backoffice es barato y el auditor lo necesita)
 * @param totalPaginas  {@code ceil(totalElements / tamaño)}
 */
public record ListadoAdminProfesionales(
        List<ProfesionalResumen> filas,
        int pagina,
        long totalElements,
        Long totalPaginas) {
}
