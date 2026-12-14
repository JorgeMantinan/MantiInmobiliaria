package es.manti.inmuebles.api.dto;

import es.manti.inmuebles.application.ListadoAdminInmuebles;
import es.manti.inmuebles.application.ListadoInmuebles;
import es.manti.inmuebles.domain.Inmueble;
import es.manti.inmuebles.domain.InmuebleAdminResumen;
import es.manti.inmuebles.domain.InmuebleDatos;
import es.manti.inmuebles.domain.InmuebleMedia;
import es.manti.inmuebles.domain.InmuebleResumen;
import es.manti.shared.pagination.CursorPage;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

import java.util.List;

/**
 * Mapeo entidad/proyección ↔ DTO del módulo inmuebles. Las entidades jamás
 * salen de aquí: la respuesta sólo contiene records de este paquete.
 *
 * <p>Issue #18: el detalle añade {@code media} (dos fuentes: el anuncio y su
 * galería) y el listado pinta {@code totalFotos} desde el mapa de recuentos de
 * UNA query agrupada — el emparejamiento id → recuento ocurre en
 * {@link #toPage(ListadoInmuebles)}.</p>
 */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface InmuebleMapper {

    /** Detalle: anuncio + galería. El backoffice pasa la lista vacía en el alta. */
    @Mapping(target = "media", source = "media")
    InmuebleResponse toResponse(Inmueble inmueble, List<InmuebleMedia> media);

    MediaResponse toMediaResponse(InmuebleMedia media);

    /**
     * Fila del listado admin (issues #21 y #79): el resumen público con su
     * recuento de galería MÁS la fecha de soft-delete.
     */
    @Mapping(target = "totalFotos", source = "totalFotos")
    InmuebleAdminSummary toAdminSummary(InmuebleAdminResumen resumen, int totalFotos);

    /**
     * Envelope del listado del backoffice: OFFSET (sin cursor), con los totales
     * SIEMPRE presentes —el COUNT del admin es barato y el auditor lo necesita—
     * y {@code nextCursor} en null.
     */
    default CursorPage<InmuebleAdminSummary> toAdminPage(ListadoAdminInmuebles listado) {
        List<InmuebleAdminSummary> content = listado.filas().stream()
                .map(fila -> toAdminSummary(fila, listado.fotos().getOrDefault(fila.id(), 0)))
                .toList();
        return new CursorPage<>(content, listado.pagina(), listado.totalElements(),
                listado.totalPaginas(), null);
    }

    /** Sólo lo que la página trajo: los ids sin galería no están en el mapa. */
    @Mapping(target = "totalFotos", source = "totalFotos")
    InmuebleSummary toSummary(InmuebleResumen resumen, int totalFotos);

    /**
     * Envelope del listado: empareja cada fila con el recuento de su id (0 si
     * la página no trajo ninguno) sin N+1 y sin exponer el mapa en la API.
     * El {@code page} lo aporta el cursor y {@code totalPages} se deriva del
     * total sólo cuando éste se conoce (issue #19).
     */
    default CursorPage<InmuebleSummary> toPage(ListadoInmuebles listado) {
        List<InmuebleSummary> content = listado.contenido().stream()
                .map(resumen -> toSummary(resumen,
                        listado.fotos().getOrDefault(resumen.id(), 0)))
                .toList();
        return new CursorPage<>(content, listado.pagina(), listado.totalElements(),
                listado.totalPaginas(), listado.cursorSiguiente());
    }

    InmuebleDatos toDatos(InmuebleRequest request);
}
