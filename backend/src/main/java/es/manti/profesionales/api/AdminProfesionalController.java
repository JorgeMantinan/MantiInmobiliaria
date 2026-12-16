package es.manti.profesionales.api;

import es.manti.profesionales.api.dto.ProfesionalAdminResponse;
import es.manti.profesionales.api.dto.ProfesionalEstadoRequest;
import es.manti.profesionales.api.dto.ProfesionalEstadoResponse;
import es.manti.profesionales.api.dto.ProfesionalMapper;
import es.manti.profesionales.application.GestionProfesionalService;
import es.manti.profesionales.domain.EstadoProfesional;
import es.manti.shared.pagination.CursorPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Backoffice de profesionales (rol ADMIN vía {@code @PreAuthorize} en clase).
 * Las rutas NO se abren en {@code SecurityConfig}: un anónimo recibe 401 en la
 * cadena de seguridad y un USER sin rol, 403 aquí.
 *
 * <p>El listado pagina por OFFSET dentro del envelope compartido
 * {@code CursorPage} (issue #150), igual que el resto de backoffice.</p>
 */
@Tag(name = "Profesionales (admin)",
        description = "Moderación de altas de profesionales (requiere rol ADMIN)")
@RestController
@RequestMapping("/api/v1/admin/profesionales")
@Validated
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminProfesionalController {

    private final GestionProfesionalService service;
    private final ProfesionalMapper mapper;

    @GetMapping
    @Operation(operationId = "listarProfesionales",
            summary = "Lista profesionales del backoffice por estado",
            description = "Envelope `CursorPage` (`content, page, totalElements, "
                    + "totalPages, nextCursor`) paginado por OFFSET (`page` 0-based, "
                    + "`size` acotado a 1..100). Más recientes primero, con sus gremios "
                    + "en `slug`. Si se omite `estado`, incluye todos. `totalElements`/"
                    + "`totalPages` viajan SIEMPRE (el COUNT del backoffice es barato) "
                    + "y `nextCursor` es siempre null.",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Página de profesionales (envelope CursorPage)"),
            @ApiResponse(responseCode = "400", description = "`estado` no admitido "
                    + "(PENDIENTE, ACTIVO o RECHAZADO): ProblemDetail con errors[]",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Sin token",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Token sin rol ADMIN",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<CursorPage<ProfesionalAdminResponse>> listar(
            @Parameter(description = "Estado a filtrar (PENDIENTE, ACTIVO o RECHAZADO); "
                    + "si se omite, todos")
            @RequestParam(required = false) EstadoProfesional estado,
            @Parameter(description = "Índice de página, empezando en 0 "
                    + "(se acota a 0..10.000)", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Tamaño de página, 1..100 (20 por defecto)", example = "20")
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(mapper.toAdminPage(service.listar(estado, page, size)));
    }

    @PatchMapping("/{id}")
    @Operation(operationId = "actualizarEstadoProfesional",
            summary = "Cambia el estado de un profesional",
            description = "Sólo admite `ACTIVO` (puede recibir solicitudes) o `RECHAZADO`. "
                    + "Un profesional `PENDIENTE` aprobado pasa a `ACTIVO`; desde `ACTIVO` ya no "
                    + "vuelve a `PENDIENTE`. Control optimista (`@Version`): si otro administrador "
                    + "moderó al profesional mientras el cliente tenía la lista abierta, responde "
                    + "409 `conflicto-concurrencia` y hay que recargar la lista.",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Estado actualizado: {id, estado}"),
            @ApiResponse(responseCode = "400", description = "Validación fallida: el estado debe ser "
                    + "ACTIVO o RECHAZADO (ProblemDetail con errors[])",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Sin token",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Token sin rol ADMIN",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Profesional inexistente",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "Conflicto de concurrencia: otro "
                    + "administrador modificó al profesional entre la lectura y la escritura "
                    + "(type `conflicto-concurrencia`; recarga la lista)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<ProfesionalEstadoResponse> cambiarEstado(
            @Parameter(description = "Identificador del profesional", example = "1")
            @PathVariable Long id,
            @Valid @RequestBody ProfesionalEstadoRequest request,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(mapper.toEstadoResponse(
                service.cambiarEstado(id, EstadoProfesional.valueOf(request.estado()), jwt.getSubject())));
    }
}
