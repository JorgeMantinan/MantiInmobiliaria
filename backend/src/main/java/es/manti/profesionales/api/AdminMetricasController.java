package es.manti.profesionales.api;

import es.manti.profesionales.api.dto.MetricasAdminResponse;
import es.manti.profesionales.api.dto.MetricasMapper;
import es.manti.profesionales.application.MetricasAdminService;
import io.swagger.v3.oas.annotations.Operation;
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
import org.springframework.web.bind.annotation.RestController;

/**
 * Panel de métricas del backoffice (rol ADMIN vía {@code @PreAuthorize} en
 * clase, mismo patrón que el resto de controllers admin).
 *
 * <p>Un solo endpoint que devuelve conteos baratos (COUNT por consulta,
 * sin N+1): outbox por estado, solicitudes por estado, alertas activas,
 * inmuebles totales/eliminados y usuarios totales.</p>
 */
@Tag(name = "Métricas (admin)",
        description = "Conteos globales del sistema para el panel del backoffice (requiere rol ADMIN)")
@RestController
@RequestMapping("/api/v1/admin/metricas")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminMetricasController {

    private final MetricasAdminService service;
    private final MetricasMapper mapper;

    @GetMapping
    @Operation(operationId = "obtenerMetricas",
            summary = "Obtiene las métricas globales del sistema",
            description = "Conteos baratos para el panel del backoffice: notificaciones "
                    + "del outbox por estado (`PENDIENTE`/`ENVIADA`/`FALLIDA`), "
                    + "solicitudes por estado (`NUEVA`/`CERRADA`), alertas de búsqueda "
                    + "activas, inmuebles totales y borrados lógicamente, y usuarios "
                    + "totales. `generadoEn` marca el instante del cómputo (ISO-8601).",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Conteos del sistema",
                    content = @Content(schema = @Schema(implementation = MetricasAdminResponse.class))),
            @ApiResponse(responseCode = "401", description = "Sin token",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Token sin rol ADMIN",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<MetricasAdminResponse> obtener() {
        return ResponseEntity.ok(mapper.toResponse(service.obtener()));
    }
}
