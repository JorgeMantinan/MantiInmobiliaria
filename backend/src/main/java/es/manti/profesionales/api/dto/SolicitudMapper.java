package es.manti.profesionales.api.dto;

import es.manti.profesionales.application.ListadoAdminSolicitudes;
import es.manti.profesionales.application.NuevaSolicitudCommand;
import es.manti.profesionales.application.SolicitudResumen;
import es.manti.profesionales.domain.Solicitud;
import es.manti.shared.pagination.CursorPage;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

import java.util.List;

/**
 * Mapeador de solicitudes (MapStruct, bean Spring). Los enums del dominio se
 * serializan como su nombre ({@code NUEVA}), que es el contrato de la API; la
 * entidad sólo aparece en las firmas, nunca en un payload.
 */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface SolicitudMapper {

    NuevaSolicitudCommand toCommand(SolicitudCreateRequest request);

    SolicitudResponse toResponse(Solicitud solicitud);

    SolicitudAdminResponse toAdminResponse(SolicitudResumen resumen);

    List<SolicitudAdminResponse> toAdminResponseList(List<SolicitudResumen> resumenes);

    /**
     * Envelope del listado del backoffice: OFFSET (sin cursor), con los totales
     * SIEMPRE presentes y {@code nextCursor} en null (issue #150).
     */
    default CursorPage<SolicitudAdminResponse> toAdminPage(ListadoAdminSolicitudes listado) {
        return new CursorPage<>(toAdminResponseList(listado.filas()), listado.pagina(),
                listado.totalElements(), listado.totalPaginas(), null);
    }
}
