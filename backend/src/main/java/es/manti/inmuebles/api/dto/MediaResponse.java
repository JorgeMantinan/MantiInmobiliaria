package es.manti.inmuebles.api.dto;

import es.manti.inmuebles.domain.TipoMedia;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Un elemento de la galería de un inmueble. Se devuelve en el DETALLE
 * ({@code InmuebleResponse.media}) y en las respuestas del backoffice.
 *
 * <p>{@code id} va PRIMERO y es lo que el backoffice usa en
 * {@code PATCH/DELETE /api/v1/admin/inmuebles/{id}/media/{mediaId}} y como
 * {@code key} de la lista del front (issue #18 / review del PR #125).</p>
 */
@Schema(description = "Elemento de la galería multimedia de un inmueble")
public record MediaResponse(
        @Schema(description = "Identificador del elemento de la galería", example = "3")
        Long id,

        @Schema(description = "Tipo de elemento", example = "FOTO")
        TipoMedia tipo,

        @Schema(description = "Ruta pública servida por el frontend",
                example = "/media/inmuebles/1/01.webp")
        String ruta,

        @Schema(description = "Posición en la galería (única por inmueble)",
                example = "1")
        Short orden,

        @Schema(description = "Título descriptivo de la foto; null si no consta",
                example = "Salón")
        String titulo) {
}
