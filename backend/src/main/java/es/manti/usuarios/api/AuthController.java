package es.manti.usuarios.api;

import es.manti.usuarios.api.dto.AuthMapper;
import es.manti.usuarios.api.dto.AuthResponse;
import es.manti.usuarios.api.dto.LoginRequest;
import es.manti.usuarios.api.dto.OAuth2TokenRequest;
import es.manti.usuarios.api.dto.PasswordForgotRequest;
import es.manti.usuarios.api.dto.PasswordResetRequest;
import es.manti.usuarios.api.dto.RegistroRequest;
import es.manti.usuarios.api.dto.RegistroResponse;
import es.manti.usuarios.api.dto.UsuarioSummary;
import es.manti.usuarios.application.AuthProperties;
import es.manti.usuarios.application.AuthResult;
import es.manti.usuarios.application.AuthService;
import es.manti.usuarios.application.PasswordResetService;
import es.manti.usuarios.application.RegistroCommand;
import es.manti.usuarios.domain.TokenInvalidoException;
import es.manti.usuarios.domain.Usuario;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.WebUtils;

import java.time.Duration;

/**
 * Endpoints de autenticación. El refresh token SÓLO viaja en cookie
 * {@code HttpOnly} con path {@code /api/v1/auth}; el access token se devuelve
 * en el body y el cliente lo envía en {@code Authorization: Bearer}.
 */
@Tag(name = "Auth", description = "Registro, login email/password, refresh y login con Google")
@RestController
@RequestMapping("/api/v1/auth")
@Validated
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final PasswordResetService passwordResetService;
    private final AuthMapper mapper;
    private final AuthProperties properties;

    /**
     * Aviso idéntico en CUALQUIER caso (deuda técnica #4): ni el status ni
     * el cuerpo distinguen si el email ya estaba registrado. El registro ya
     * NO emite sesión (eso era el oráculo): para entrar, el cliente pide la
     * sesión con {@code POST /api/v1/auth/login}.
     */
    static final String MENSAJE_REGISTRO =
            "Registro recibido: si el email no estaba registrado, tu cuenta ya está creada; "
                    + "inicia sesión con tu email y contraseña.";

    @PostMapping("/register")
    @SecurityRequirements   // endpoint público: security: [] en la spec
    @Operation(summary = "Registra un usuario (respuesta idéntica exista o no el email)",
            description = "El password se comprueba contra las filtraciones públicas de Have I "
                    + "Been Pwned (k-anonymity, issue #10): si aparece, se responde 400 con "
                    + "`errors[0].field = password`. La respuesta es SIEMPRE 202 con el mismo "
                    + "cuerpo, también si el email ya estaba registrado (sin enumeración de "
                    + "emails); el registro ya no emite sesión, para entrar hay que llamar a "
                    + "`POST /api/v1/auth/login`.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Registro recibido (respuesta idéntica "
                    + "si el email ya estaba registrado)"),
            @ApiResponse(responseCode = "400", description = "Validación fallida o contraseña "
                    + "comprometida en filtraciones públicas (ProblemDetail)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "Conflicto de integridad ajeno al "
                    + "email (no depende de su existencia; nunca revela si el email estaba "
                    + "registrado)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Demasiados intentos (rate limit)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<RegistroResponse> registrar(@Valid @RequestBody RegistroRequest request) {
        authService.registrar(
                new RegistroCommand(request.nombre(), request.email(), request.password()));
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(new RegistroResponse(MENSAJE_REGISTRO));
    }

    @PostMapping("/login")
    @SecurityRequirements   // endpoint público: security: [] en la spec
    @Operation(summary = "Autentica con email y password",
            description = "Además del rate limit por IP, el login aplica backoff exponencial por "
                    + "cuenta tras fallos consecutivos (issue #10) y una ventana por la "
                    + "combinación IP+email (issue #5); ambas responden 429 con Retry-After.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Credenciales válidas; sesión emitida"),
            @ApiResponse(responseCode = "401", description = "Credenciales incorrectas (ProblemDetail)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Demasiados intentos (rate limit por IP, "
                    + "backoff de la cuenta o ventana IP+email)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthResult result = authService.login(request.email(), request.password());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieSesion(result.refreshToken()).toString())
                .body(mapper.toResponse(result));
    }

    @PostMapping("/refresh")
    @SecurityRequirements   // autenticado por cookie: security: [] en la spec
    @Operation(summary = "Rota el refresh token de la cookie y emite un nuevo access token",
            description = "Requiere la cookie httpOnly de refresh y la cabecera "
                    + "`X-Requested-With: XMLHttpRequest` (protección CSRF elegida).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Sesión renovada"),
            @ApiResponse(responseCode = "401", description = "Refresh token inválido o caducado",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Falta la cabecera X-Requested-With",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Demasiadas peticiones (rate limit por IP; "
                    + "issue #17)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<AuthResponse> refrescar(HttpServletRequest request) {
        String token = leerCookieSesion(request);
        if (token == null) {
            throw new TokenInvalidoException();
        }
        AuthResult result = authService.refrescar(token);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieSesion(result.refreshToken()).toString())
                .body(mapper.toResponse(result));
    }

    @PostMapping("/logout")
    @SecurityRequirements   // autenticado por cookie: security: [] en la spec
    @Operation(summary = "Invalida el refresh token y borra la cookie",
            description = "Requiere la cabecera `X-Requested-With: XMLHttpRequest` (protección CSRF elegida).")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Sesión cerrada (siempre, aunque el token fuera inválido)"),
            @ApiResponse(responseCode = "403", description = "Falta la cabecera X-Requested-With",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<Void> cerrarSesion(HttpServletRequest request, HttpServletResponse response) {
        authService.logout(leerCookieSesion(request));
        // Sesión fantasma: el flujo JWT no necesita JSESSIONID persistente
        // (sólo se crea durante el baile OAuth2 de Google), así que al cerrar
        // la sesión se invalida y se limpia el SecurityContext.
        HttpSession sesion = request.getSession(false);
        if (sesion != null) {
            sesion.invalidate();
        }
        SecurityContextHolder.clearContext();
        response.addHeader(HttpHeaders.SET_COOKIE, cookieBorrada().toString());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    @Operation(summary = "Devuelve el usuario autenticado (access token requerido)",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Usuario autenticado"),
            @ApiResponse(responseCode = "401", description = "Sin token o token caducado",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<UsuarioSummary> usuarioActual(
            @Parameter(description = "Access token JWT", required = true)
            @AuthenticationPrincipal Jwt jwt) {
        Usuario usuario = authService.obtener(idDesdeToken(jwt));
        return ResponseEntity.ok(mapper.toUsuarioSummary(usuario));
    }

    @PostMapping("/oauth2/token")
    @SecurityRequirements   // endpoint público: security: [] en la spec
    @Operation(summary = "Canjea el código del callback de Google por la sesión",
            description = "Segundo paso del flujo Google: el frontend intercambia aquí el "
                    + "código opaco de un solo uso recibido en /auth/google/callback.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Código válido; sesión emitida"),
            @ApiResponse(responseCode = "400", description = "Código ausente o inválido (ProblemDetail)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Código inválido o caducado",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Demasiadas peticiones (rate limit por IP; "
                    + "issue #17)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<AuthResponse> canjearCodigoGoogle(
            @Valid @RequestBody OAuth2TokenRequest body) {
        AuthResult result = authService.canjearCodigoGoogle(body.code());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieSesion(result.refreshToken()).toString())
                .body(mapper.toResponse(result));
    }

    @PostMapping("/password/forgot")
    @SecurityRequirements   // endpoint público: security: [] en la spec
    @Operation(operationId = "solicitarPasswordOlvidada",
            summary = "Pide el enlace de restablecimiento de contraseña",
            description = "Si el email corresponde a una cuenta CON contraseña, se envía un enlace "
                    + "`FRONTEND_URL/restablecer?token=<opaco>` (el token, opaco y de un solo uso, "
                    + "caduca en `auth.password-reset.ttl`, 15 min por defecto). Si la cuenta ya "
                    + "tiene un enlace vigente no se envía otro (el primero sigue siendo válido). "
                    + "El envío del email es asíncrono: el 202 no espera al proveedor. La "
                    + "respuesta es SIEMPRE `202 Accepted` aunque la cuenta no exista (sin "
                    + "enumeración de emails ni por tiempo de respuesta) y aunque el proveedor de "
                    + "email falle. Rate limit: 5 peticiones/hora por IP.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Solicitud aceptada (siempre; "
                    + "no revela si la cuenta existe)"),
            @ApiResponse(responseCode = "400", description = "Validación fallida (ProblemDetail)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Demasiadas peticiones (rate limit)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<Void> solicitarPasswordOlvidada(
            @Valid @RequestBody PasswordForgotRequest request) {
        passwordResetService.solicitar(request.email());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/password/reset")
    @SecurityRequirements   // endpoint público: security: [] en la spec
    @Operation(operationId = "restablecerPassword",
            summary = "Restablece la contraseña con el token del email",
            description = "Canjea el token de un solo uso: guarda la contraseña nueva con BCrypt, "
                    + "invalida el token y revoca TODA la familia de refresh tokens del usuario "
                    + "(las sesiones abiertas quedan fuera). Si la contraseña nueva aparece en "
                    + "filtraciones públicas (HIBP, issue #10) se responde 400 con "
                    + "`errors[0].field = password` y el token sigue vigente. Rate limit: "
                    + "10 peticiones/hora por IP.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Contraseña actualizada; sesión cerrada"),
            @ApiResponse(responseCode = "400", description = "Token inválido, caducado o ya usado, "
                    + "validación fallida o contraseña comprometida (ProblemDetail)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Demasiadas peticiones (rate limit)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))})
    public ResponseEntity<Void> restablecerPassword(
            @Valid @RequestBody PasswordResetRequest request) {
        passwordResetService.restablecer(request.token(), request.password());
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------------
    // Cookies
    // ------------------------------------------------------------------

    private ResponseCookie cookieSesion(String valor) {
        return ResponseCookie.from(properties.cookie().name(), valor)
                .path(properties.cookie().path())
                .httpOnly(true)
                .secure(properties.cookie().secure())
                .sameSite(properties.cookie().sameSite())
                .maxAge(properties.jwt().refreshTokenTtl())
                .build();
    }

    private ResponseCookie cookieBorrada() {
        return ResponseCookie.from(properties.cookie().name(), "")
                .path(properties.cookie().path())
                .httpOnly(true)
                .secure(properties.cookie().secure())
                .sameSite(properties.cookie().sameSite())
                .maxAge(Duration.ZERO)
                .build();
    }

    private String leerCookieSesion(HttpServletRequest request) {
        Cookie cookie = WebUtils.getCookie(request, properties.cookie().name());
        return cookie != null ? cookie.getValue() : null;
    }

    private static Long idDesdeToken(Jwt jwt) {
        try {
            return Long.valueOf(jwt.getSubject());
        } catch (RuntimeException e) {
            throw new TokenInvalidoException();
        }
    }
}
