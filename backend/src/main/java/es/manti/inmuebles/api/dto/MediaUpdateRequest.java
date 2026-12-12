package es.manti.inmuebles.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * PATCH parcial de un elemento de la galería: sólo se modifican los campos
 * presentes (null = no tocar). No admite cambiar {@code ruta} ni {@code tipo}.
 */
@Schema(description = "Actualización parcial de un elemento de la galería")
public record MediaUpdateRequest(
        @Schema(description = "Nueva posición en la galería", example = "2")
        @Min(value = 0, message = "no puede ser negativo")
        Short orden,

        @Schema(description = "Nuevo título", example = "Salón reformado")
        @Size(max = 120, message = "no puede superar 120 caracteres")
        String titulo) {
}
