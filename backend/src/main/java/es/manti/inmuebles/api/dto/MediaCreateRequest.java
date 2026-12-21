package es.manti.inmuebles.api.dto;

import es.manti.inmuebles.domain.TipoMedia;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Alta de un elemento de la galería por RUTA (el archivo ya está en el
 * directorio de medios). La ruta DEBE empezar por {@code /media/}: no se
 * aceptan rutas arbitrarias (issue #18).
 */
@Schema(description = "Alta de un elemento de la galería por ruta")
public record MediaCreateRequest(
        @Schema(description = "Tipo de elemento", example = "FOTO")
        @NotNull(message = "es obligatorio")
        TipoMedia tipo,

        @Schema(description = "Ruta pública del archivo dentro de /media/",
                example = "/media/inmuebles/1/01.webp")
        @NotBlank(message = "es obligatoria")
        @Size(max = 300, message = "no puede superar 300 caracteres")
        @Pattern(regexp = "^/media/(?!.*\\.\\.)[A-Za-z0-9._/-]+$",
                message = "debe empezar por /media/ y no contener segmentos '..'")
        String ruta,

        @Schema(description = "Posición en la galería; si se omite se usa max(orden)+1",
                example = "1")
        @Min(value = 0, message = "no puede ser negativo")
        Short orden,

        @Schema(description = "Título descriptivo", example = "Salón con balcón")
        @Size(max = 120, message = "no puede superar 120 caracteres")
        String titulo) {
}
