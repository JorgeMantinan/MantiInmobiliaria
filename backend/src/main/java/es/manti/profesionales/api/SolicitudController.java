package es.manti.profesionales.api;

import es.manti.profesionales.api.dto.SolicitudCreateRequest;
import es.manti.profesionales.api.dto.SolicitudMapper;
import es.manti.profesionales.api.dto.SolicitudResponse;
import es.manti.profesionales.application.AltaSolicitud;
import es.manti.profesionales.application.SolicitudService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.function.Predicate;

/**
 * Solicitud de servicio desde el portal ({@code POST /api/v1/solicitudes},
 * permitAll). Protegida por rate limit por IP (10/hora), su outbox de
 * notificaciones se escribe en la MISMA transacción del alta y la cabecera
 * opcional {@code Idempotency-Key} evita duplicar la solicitud ante un doble
 * envío (skill api-rest #9).
 */
@Tag(name = "Solicitudes", description = "Solicitud de servicio de un usuario del portal (sin autenticación)")
@RestController
@RequestMapping("/api/v1/solicitudes")
@Validated
@RequiredArgsConstructor
public class SolicitudController {

    private final SolicitudService service;
    private final SolicitudMapper mapper;

    @PostMapping
    @Operation(operationId = "crearSolicitud",
            summary = "Crea una solicitud de servicio",
            description = "Alta anónima de una petición de trabajo (municipio, descripción y 1..8 "
                    + "gremios del catálogo). En la MISMA transacción se encolan las notificaciones "
                    + "a los profesionales ACTIVOS que compartan algún gremio (outbox). "
                    + "Rate limit: 10 peticiones/hora por IP. Cabecera opcional `Idempotency-Key` "
                    + "(entre 16 y 64 caracteres): reenviar la MISMA clave devuelve la respuesta "
                    + "original (replay, mismo id) en vez de crear una segunda solicitud; dos "
                    + "envíos simultáneos con la misma clave también terminan en el mismo replay "
                    + "(el segundo reintenta la lectura en una transacción nueva) y una clave "
                    + "reutilizada con un cuerpo distinto responde 409. "
                    + "Sin `Location`: el recurso no tiene GET público.")
    @SecurityRequirements   // endpoint público: security: [] en la spec
    @ApiResponses({
            @ApiResponse(responseCode = "201",
                    description = "Solicitud creada en estado NUEVA (sin `Location`: "
                            + "el recurso no tiene GET público)"),
            @ApiResponse(responseCode = "400", description = "Validación fallida o gremios inexistentes "
                    + "(ProblemDetail con errors[])",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "`Idempotency-Key` reutilizada con un "
                    + "cuerpo distinto al de la petición original (ProblemDetail)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Rate limit por IP superado (10/hora)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<SolicitudResponse> crear(
            @Valid @RequestBody SolicitudCreateRequest request,
            @Parameter(description = "Clave opcional de idempotencia (entre 16 y 64 caracteres, "
                    + "sin espacios en blanco): la misma clave devuelve la respuesta original "
                    + "en vez de duplicar la solicitud",
                    in = ParameterIn.HEADER)
            @RequestHeader(name = "Idempotency-Key", required = false)
            @Size(min = 16, max = 64, message = "debe tener entre 16 y 64 caracteres")
            @Pattern(regexp = "\\S{16,64}",
                    message = "debe tener entre 16 y 64 caracteres sin espacios en blanco")
            String claveIdempotencia,
            HttpServletRequest peticion) {
        AltaSolicitud alta = service.crear(mapper.toCommand(request), claveIdempotencia,
                ipOrigen(peticion));
        return ResponseEntity
                .status(HttpStatus.valueOf(alta.codigo()))
                .body(mapper.toResponse(alta.solicitud()));
    }

    /**
     * IP del solicitante con la MISMA fuente que el rate limit
     * ({@code remoteAddr}); la estrategia de forward-headers la convierte en
     * la real detrás del proxy. La asunción de que el proxy SOBRESCRIBE
     * {@code X-Forwarded-For} (y no lo concatena) está documentada en el
     * javadoc de {@code AuthRateLimitFilter}: si el header llegara sin
     * sobrescribir, un atacante ganaría ventanas nuevas por petición — aquí
     * sólo implicaría guardar una IP falsa como clave de conteo.
     *
     * <p>Validación ANTES de persistir (review PR #152): con el proxy mal
     * configurado {@code remoteAddr} puede traer basura o algo más largo que
     * el {@code varchar(45)} (rompería el alta con un 500). Sólo se guarda
     * si parsea como IP real; si no, {@code NULL} — esa fila queda sólo bajo
     * el tope global. La IP se normaliza con {@code getHostAddress()} para
     * que la misma máquina cuente siempre igual (p. ej. {@code ::ffff:a.b.c.d}
     * y {@code a.b.c.d} son el mismo origen). Se guarda en el outbox y NUNCA
     * se loguea.</p>
     */
    private static String ipOrigen(HttpServletRequest peticion) {
        String ip = peticion.getRemoteAddr();
        if (ip == null || ip.isBlank() || ip.length() > 45 || !IP_LITERAL.test(ip)) {
            return null;
        }
        try {
            return InetAddress.getByName(ip).getHostAddress();
        } catch (UnknownHostException noEsUnaIp) {
            return null;
        }
    }

    /**
     * Guardia barata para NO disparar resoluciones DNS con basura: sólo
     * cadenas con dígitos, hexadecimales, puntos y dos puntos (la forma de
     * cualquier IP literal) pasan al parseo estricto de {@link InetAddress}.
     */
    private static final Predicate<String> IP_LITERAL =
            valor -> valor.matches("[0-9A-Fa-f:.]+") && (valor.contains(".") || valor.contains(":"));
}
