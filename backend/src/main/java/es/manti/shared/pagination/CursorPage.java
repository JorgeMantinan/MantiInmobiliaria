package es.manti.shared.pagination;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Envelope de listado paginado de la API (issue #19): único formato de página
 * para todos los listados del monolito (inmuebles, swipes y backoffice), en
 * lugar de un record duplicado byte a byte por módulo.
 *
 * <p>Los listados por CURSOR (públicos) rellenan {@code nextCursor} y sólo
 * pagan {@code totalElements}/{@code totalPages} en la PRIMERA página (skill
 * consultas-eficientes: sin COUNT por cada salto). Los listados OFFSET del
 * backoffice rellenan siempre los totales y dejan {@code nextCursor} en
 * {@code null}.</p>
 *
 * @param content       filas de la página (proyección ligera, nunca entidades)
 * @param page          índice de la página actual, empezando en 0
 * @param totalElements total de filas que cumplen el filtro; {@code null} en
 *                      páginas posteriores de un listado por cursor (sólo la
 *                      primera paga el COUNT)
 * @param totalPages    total de páginas ({@code ceil(totalElements / tamaño)});
 *                      {@code null} cuando no se conoce {@code totalElements}
 * @param nextCursor    cursor opaco para la página siguiente; {@code null} si
 *                      no hay más páginas (o si el listado es offset)
 */
@Schema(description = "Página de un listado paginado")
public record CursorPage<T>(
        @Schema(description = "Filas de la página")
        List<T> content,

        @Schema(description = "Índice de la página actual, empezando en 0",
                example = "0")
        int page,

        @Schema(description = "Total de filas que cumplen el filtro "
                + "(sólo la primera página de los listados por cursor)",
                example = "35")
        Long totalElements,

        @Schema(description = "Total de páginas (sólo cuando se conoce "
                + "totalElements)", example = "2")
        Long totalPages,

        @Schema(description = "Cursor opaco para la página siguiente; "
                + "null si no hay más páginas",
                example = "Q1JFQURPX0RFU0N8MjAyNi0wOS0wMVQxMDowMDowMFp8M3wx")
        String nextCursor) {
}
