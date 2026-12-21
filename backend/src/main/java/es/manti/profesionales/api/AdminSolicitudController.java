package es.manti.profesionales.api;

import es.manti.profesionales.api.dto.SolicitudAdminResponse;
import es.manti.profesionales.api.dto.SolicitudMapper;
import es.manti.profesionales.application.SolicitudService;
import es.manti.shared.pagination.CursorPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Backoffice de solicitudes (rol ADMIN vía {@code @PreAuthorize} en clase).
 *
 * <p>El listado pagina por OFFSET dentro del envelope compartido
 * {@code CursorPage} (issue #150); el cierre de solicitudes llega en una
 * fase posterior.</p>
 */
@Tag(name = "Solicitudes (admin)", description = "Listado de solicitudes recibidas (requiere rol ADMIN)")
@RestController
@RequestMapping("/api/v1/admin/solicitudes")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminSolicitudController {

    private final SolicitudService service;
    private final SolicitudMapper mapper;

    @GetMapping
    @Operation(operationId = "listarSolicitudes",
            summary = "Lista las solicitudes del backoffice",
            description = "Envelope `CursorPage` (`content, page, totalElements, "
                    + "totalPages, nextCursor`) paginado por OFFSET (`page` 0-based, "
                    + "`size` acotado a 1..100), más recientes primero, con sus gremios "
                    + "pedidos en `slug`. `totalElements`/`totalPages` viajan SIEMPRE "
                    + "(el COUNT del backoffice es barato) y `nextCursor` es siempre null.",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Página de solicitudes (envelope CursorPage)"),
            @ApiResponse(responseCode = "401", description = "Sin token",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Token sin rol ADMIN",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<CursorPage<SolicitudAdminResponse>> listar(
            @Parameter(description = "Índice de página, empezando en 0 "
                    + "(se acota a 0..10.000)", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Tamaño de página, 1..100 (20 por defecto)", example = "20")
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(mapper.toAdminPage(service.listar(page, size)));
    }
}
