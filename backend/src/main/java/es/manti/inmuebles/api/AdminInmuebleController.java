package es.manti.inmuebles.api;

import es.manti.inmuebles.api.dto.InmuebleAdminSummary;
import es.manti.inmuebles.api.dto.InmuebleMapper;
import es.manti.inmuebles.api.dto.InmuebleRequest;
import es.manti.inmuebles.api.dto.InmuebleResponse;
import es.manti.inmuebles.application.GestionInmuebleService;
import es.manti.inmuebles.application.ListadoAdminCommand;
import es.manti.inmuebles.application.ListadoAdminInmuebles;
import es.manti.inmuebles.domain.EstadoInmueble;
import es.manti.inmuebles.domain.Inmueble;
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
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/**
 * Backoffice de inmuebles. Autorización de ROL a nivel de CLASE:
 * {@code @PreAuthorize("hasRole('ADMIN')")} — primer uso real de autorización
 * metodológica del proyecto ({@code @EnableMethodSecurity} ya activo).
 * Las rutas de escritura NO se abren en SecurityConfig: un anónimo recibe 401
 * en la cadena de seguridad y un USER con token correcto 403 aquí.
 */
@Tag(name = "Inmuebles (admin)",
        description = "Listado, alta, actualización y borrado de inmuebles (requiere rol ADMIN)")
@RestController
@RequestMapping("/api/v1/admin/inmuebles")
@Validated
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminInmuebleController {

    private final GestionInmuebleService service;
    private final InmuebleMapper mapper;

    @GetMapping
    @Operation(summary = "Lista inmuebles del backoffice",
            description = "Envelope `CursorPage` (`content, page, totalElements, "
                    + "totalPages, nextCursor`) paginado por OFFSET (`page` 0-based, "
                    + "`size` acotado a 1..100). Por defecto sólo muestra inmuebles "
                    + "vigentes; con `incluyeEliminados=true` incluye también los "
                    + "borrados lógicos con su `eliminadoEn` (auditoría, issues #21 "
                    + "y #79). `totalElements`/`totalPages` viajan SIEMPRE (el COUNT "
                    + "del backoffice es barato) y `nextCursor` es siempre null.",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Página de inmuebles del backoffice"),
            @ApiResponse(responseCode = "400", description = "`municipio` de más de 120 caracteres "
                    + "(Validación fallida con errors[])",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Sin token",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Token sin rol ADMIN",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<CursorPage<InmuebleAdminSummary>> listar(
            @Parameter(description = "Índice de página, empezando en 0 "
                    + "(se acota a 0..10.000)",
                    example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Tamaño de página, 1..100 (20 por defecto)", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "Incluye también los inmuebles borrados lógicamente, "
                    + "con su `eliminadoEn` (auditoría de borrados)")
            @RequestParam(defaultValue = "false") boolean incluyeEliminados,
            @Parameter(description = "Estado comercial (VENTA o ALQUILER)")
            @RequestParam(required = false) EstadoInmueble estado,
            @Parameter(description = "Municipio, coincidencia parcial e insensible a mayúsculas (máx. 120)")
            @RequestParam(required = false) @Size(max = 120) String municipio,
            @Parameter(description = "Sólo destacados (true) o sólo no destacados (false)")
            @RequestParam(required = false) Boolean destacado) {
        ListadoAdminInmuebles listado = service.listar(new ListadoAdminCommand(
                estado, municipio, destacado, incluyeEliminados, page, size));
        return ResponseEntity.ok(mapper.toAdminPage(listado));
    }

    @PostMapping
    @Operation(summary = "Crea un inmueble", security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Creado; cabecera Location con el recurso público"),
            @ApiResponse(responseCode = "400", description = "Validación fallida (ProblemDetail con errors[])",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Sin token",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Token sin rol ADMIN",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<InmuebleResponse> crear(@Valid @RequestBody InmuebleRequest request) {
        Inmueble creado = service.crear(mapper.toDatos(request));
        return ResponseEntity.status(HttpStatus.CREATED)
                .location(URI.create("/api/v1/inmuebles/" + creado.getId()))
                .body(mapper.toResponse(creado, List.of()));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Actualiza un inmueble (PUT completo)",
            description = "Reemplaza la representación completa del recurso; los campos "
                    + "no enviados (opcional: `destacado`) conservan su valor.",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Inmueble actualizado"),
            @ApiResponse(responseCode = "400", description = "Validación fallida (ProblemDetail con errors[])",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Sin token",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Token sin rol ADMIN",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Inexistente",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "Inmueble ya eliminado (soft-delete); no se reescribe un borrado",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<InmuebleResponse> actualizar(
            @Parameter(description = "Identificador del inmueble", example = "1")
            @PathVariable Long id,
            @Valid @RequestBody InmuebleRequest request) {
        Inmueble actualizado = service.actualizar(id, mapper.toDatos(request));
        return ResponseEntity.ok(mapper.toResponse(actualizado, List.of()));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Elimina un inmueble (soft-delete)",
            description = "Marca `eliminado_en`: desaparece del listado y del detalle público, "
                    + "pero la fila se conserva (auditoría).",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Eliminado (sin cuerpo)"),
            @ApiResponse(responseCode = "401", description = "Sin token",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Token sin rol ADMIN",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Inexistente",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "Inmueble ya eliminado (soft-delete); no se repite el borrado",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<Void> eliminar(
            @Parameter(description = "Identificador del inmueble", example = "1")
            @PathVariable Long id) {
        service.eliminar(id);
        return ResponseEntity.noContent().build();
    }
}
