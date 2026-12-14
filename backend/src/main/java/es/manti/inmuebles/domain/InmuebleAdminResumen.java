package es.manti.inmuebles.domain;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Proyección ligera del listado ADMIN (issues #21 y #79): los mismos campos que
 * {@link InmuebleResumen} MÁS {@code eliminadoEn}, que la API pública nunca
 * expone. Sin {@code descripcion} ni {@code direccion}: el backoffice las pide en
 * el detalle ({@code PUT /api/v1/admin/inmuebles/{id}}).
 *
 * @param id          identificador
 * @param titulo      título del anuncio
 * @param precio      precio en euros (numeric)
 * @param tipo        tipo de inmueble
 * @param estado      VENTA o ALQUILER
 * @param superficieM2 superficie en m² (null si no consta)
 * @param habitaciones nº de habitaciones (null si no consta)
 * @param banios      nº de baños (null si no consta)
 * @param municipio   municipio
 * @param provincia   provincia
 * @param imagenUrl   imagen principal (null si no consta)
 * @param destacado   marca de destacado
 * @param lat         latitud WGS84
 * @param lng         longitud WGS84
 * @param createdAt   instante de alta
 * @param eliminadoEn instante del soft-delete; {@code null} si sigue vigente
 */
public record InmuebleAdminResumen(
        Long id,
        String titulo,
        BigDecimal precio,
        TipoInmueble tipo,
        EstadoInmueble estado,
        Integer superficieM2,
        Short habitaciones,
        Short banios,
        String municipio,
        String provincia,
        String imagenUrl,
        boolean destacado,
        double lat,
        double lng,
        Instant createdAt,
        Instant eliminadoEn) {
}
