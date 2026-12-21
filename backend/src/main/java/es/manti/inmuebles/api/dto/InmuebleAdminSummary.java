package es.manti.inmuebles.api.dto;

import es.manti.inmuebles.domain.EstadoInmueble;
import es.manti.inmuebles.domain.TipoInmueble;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Fila del listado del backoffice (issues #21 y #79): el {@link InmuebleSummary}
 * público MÁS {@code eliminadoEn}, el campo que hace auditable el soft-delete y
 * que la API pública jamás expone.
 */
@Schema(description = "Resumen de un inmueble para el backoffice "
        + "(incluye la fecha de borrado lógico si lo tiene)")
public record InmuebleAdminSummary(
        @Schema(description = "Identificador", example = "1")
        Long id,

        @Schema(description = "Título del anuncio", example = "Piso céntrico con ascensor")
        String titulo,

        @Schema(description = "Precio en euros", example = "245000.00")
        BigDecimal precio,

        @Schema(description = "Tipo de inmueble", example = "PISO")
        TipoInmueble tipo,

        @Schema(description = "Estado comercial", example = "VENTA")
        EstadoInmueble estado,

        @Schema(description = "Superficie en m²", example = "96")
        Integer superficieM2,

        @Schema(description = "Habitaciones", example = "3")
        Short habitaciones,

        @Schema(description = "Baños", example = "1")
        Short banios,

        @Schema(description = "Municipio", example = "Madrid")
        String municipio,

        @Schema(description = "Provincia", example = "Madrid")
        String provincia,

        @Schema(description = "Imagen principal (URL https o ruta /media/ en dev)",
                example = "https://picsum.photos/seed/inm1/800/600")
        String imagenUrl,

        @Schema(description = "Destacado en la portada", example = "false")
        boolean destacado,

        @Schema(description = "Nº de elementos de la galería; 0 si no tiene galería",
                example = "12")
        int totalFotos,

        @Schema(description = "Latitud WGS84", example = "40.4168")
        double lat,

        @Schema(description = "Longitud WGS84", example = "-3.7038")
        double lng,

        @Schema(description = "Fecha de alta (ISO-8601)", example = "2026-09-01T10:00:00Z")
        Instant createdAt,

        @Schema(description = "Fecha del borrado lógico (soft-delete); null si sigue "
                + "vigente. Sólo lo devuelve el listado del backoffice",
                example = "2026-10-01T09:30:00Z")
        Instant eliminadoEn) {
}
