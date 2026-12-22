package es.manti.profesionales.api.dto;

import es.manti.profesionales.application.MetricasResumen;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

/**
 * Mapeador de las métricas del backoffice (MapStruct, bean Spring): la capa
 * {@code application} devuelve {@link MetricasResumen} —nunca un DTO— y el
 * mapper lo transporta al contrato de la API con los campos homónimos.
 */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface MetricasMapper {

    MetricasAdminResponse toResponse(MetricasResumen resumen);
}
