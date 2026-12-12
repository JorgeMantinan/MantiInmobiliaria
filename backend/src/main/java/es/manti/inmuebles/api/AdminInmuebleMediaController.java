package es.manti.inmuebles.api;

import es.manti.inmuebles.api.dto.InmuebleMapper;
import es.manti.inmuebles.api.dto.MediaCreateRequest;
import es.manti.inmuebles.api.dto.MediaResponse;
import es.manti.inmuebles.api.dto.MediaUpdateRequest;
import es.manti.inmuebles.application.GestionMediaService;
import es.manti.inmuebles.domain.InmuebleMedia;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;

/**
 * Galería multimedia de un inmueble en el backoffice (issue #18). Autorización
 * de ROL a nivel de clase ({@code @PreAuthorize("hasRole('ADMIN')")}), igual
 * que {@link AdminInmuebleController}: las rutas de escritura no están abiertas
 * en SecurityConfig, así que un anónimo recibe 401 en la cadena de seguridad y
 * un USER con token correcto 403 aquí.
 *
 * <p>La subida admite hasta {@code manti.media.max-bytes} (512 MB: un vídeo de
 * tour) y es la ÚNICA ruta de la API con ese techo: el {@code BodySizeLimitFilter}
 * la reconoce por su patrón y le aplica su propio límite.</p>
 */
@Tag(name = "Galería de inmuebles (admin)", description = "Galería multimedia de un inmueble: "
        + "alta por ruta, actualización, borrado y subida de archivos (requiere rol ADMIN)")
@RestController
@RequestMapping("/api/v1/admin/inmuebles/{id}/media")
@Validated
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminInmuebleMediaController {

    private final GestionMediaService service;
    private final InmuebleMapper mapper;

    @PostMapping
    @Operation(summary = "Añade un elemento a la galería por ruta",
            description = "El archivo ya debe estar en el directorio de medios; `ruta` DEBE "
                    + "empezar por `/media/` (400 en caso contrario). Si se omite `orden` se "
                    + "usa `max(orden) + 1`; un `orden` ya ocupado devuelve 409.",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Creado; cabecera Location con "
                    + "el recurso `/api/v1/admin/inmuebles/{id}/media/{mediaId}`"),
            @ApiResponse(responseCode = "400", description = "Validación fallida: `ruta` que "
                    + "no empieza por `/media/`, `orden` negativo o tipo/valores inválidos "
                    + "(ProblemDetail con errors[])",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Sin token",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Token sin rol ADMIN",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Inmueble inexistente",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "`orden` ya ocupado por otra "
                    + "media del mismo inmueble (UNIQUE inmueble_id, orden)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<MediaResponse> crear(
            @Parameter(description = "Identificador del inmueble", example = "1")
            @PathVariable Long id,
            @Valid @RequestBody MediaCreateRequest request) {
        InmuebleMedia creada = service.crear(id, request.tipo(), request.ruta(),
                request.orden(), request.titulo());
        return ResponseEntity.status(HttpStatus.CREATED)
                .location(URI.create("/api/v1/admin/inmuebles/" + id + "/media/" + creada.getId()))
                .body(mapper.toMediaResponse(creada));
    }

    @PatchMapping("/{mediaId}")
    @Operation(summary = "Actualiza orden y/o título de un elemento (PATCH parcial)",
            description = "Sólo se modifican los campos enviados; `ruta` y `tipo` no cambian.",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Elemento actualizado"),
            @ApiResponse(responseCode = "400", description = "Validación fallida (ProblemDetail con errors[])",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Sin token",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Token sin rol ADMIN",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Inmueble o media inexistente "
                    + "(o media de OTRO inmueble)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "Nuevo `orden` ya ocupado en la galería",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<MediaResponse> actualizar(
            @Parameter(description = "Identificador del inmueble", example = "1")
            @PathVariable Long id,
            @Parameter(description = "Identificador del elemento de la galería", example = "3")
            @PathVariable Long mediaId,
            @Valid @RequestBody MediaUpdateRequest request) {
        return ResponseEntity.ok(mapper.toMediaResponse(
                service.actualizar(id, mediaId, request.orden(), request.titulo())));
    }

    @DeleteMapping("/{mediaId}")
    @Operation(summary = "Elimina un elemento de la galería",
            description = "Borra la fila; el archivo se conserva en disco (no se destruyen "
                    + "bytes por una petición administrativa).",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Eliminado (sin cuerpo)"),
            @ApiResponse(responseCode = "401", description = "Sin token",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Token sin rol ADMIN",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Inmueble o media inexistente "
                    + "(o media de OTRO inmueble)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<Void> eliminar(
            @Parameter(description = "Identificador del inmueble", example = "1")
            @PathVariable Long id,
            @Parameter(description = "Identificador del elemento de la galería", example = "3")
            @PathVariable Long mediaId) {
        service.eliminar(id, mediaId);
        return ResponseEntity.noContent().build();
    }

    /**
     * {@code consumes} es parte del contrato: sin él la spec declara este
     * endpoint como {@code application/json} y el front no sabe que hay que
     * mandar {@code multipart/form-data} (review PR #125).
     */
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Sube un archivo a la galería (multipart)",
            description = "Campo `file`; la extensión decide el tipo (webp/jpg/jpeg/png → FOTO, "
                    + "mp4/webm → VIDEO) y el nombre se GENERA en el servidor "
                    + "(`carga-<epoch>-<n>.<ext>`): nunca se usa el del cliente. Tope "
                    + "`manti.media.max-bytes` (512 MB). Sin `orden` se usa `max(orden) + 1`.",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Archivo guardado y fila creada; "
                    + "cabecera Location con el recurso"),
            @ApiResponse(responseCode = "400", description = "Archivo ausente/vacío o extensión "
                    + "no admitida (ProblemDetail con errors[])",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Sin token",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Token sin rol ADMIN",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Inmueble inexistente",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "Nuevo `orden` ya ocupado en la galería",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "413", description = "Archivo por encima del tope de "
                    + "512 MB (el filtro de cuerpo corta antes por Content-Length)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "La petición no es multipart/form-data",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<MediaResponse> subir(
            @Parameter(description = "Identificador del inmueble", example = "1")
            @PathVariable Long id,
            @RequestPart("file") MultipartFile file,
            @Parameter(description = "Título opcional de la foto/vídeo", example = "Salón")
            @RequestParam(required = false) @Size(max = 120, message = "no puede superar 120 caracteres")
            String titulo,
            @Parameter(description = "Posición opcional; si se omite, max(orden) + 1",
                    example = "2")
            @RequestParam(required = false) @Min(value = 0, message = "no puede ser negativo")
            Short orden) {
        InmuebleMedia creada = service.subir(id, file, titulo, orden);
        return ResponseEntity.status(HttpStatus.CREATED)
                .location(URI.create("/api/v1/admin/inmuebles/" + id + "/media/" + creada.getId()))
                .body(mapper.toMediaResponse(creada));
    }
}
