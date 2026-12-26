package es.manti.usuarios.api;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import es.manti.shared.notificaciones.EmailNotificadorPort;
import es.manti.shared.notificaciones.NotificacionException;
import es.manti.usuarios.application.PasswordResetService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Flujo forgot/reset de contraseña (issue #57) contra PostgreSQL real.
 *
 * <p>El puerto de email va mockeado: los tests verifican QUÉ enlace se envía
 * sin depender de Brevo (en test no hay credencial, así que el adaptador real
 * fallaría antes de salir a la red). Se activa
 * {@code manti.notificaciones.enabled=true} porque el sender respeta ese
 * interruptor (Bajo de la revisión) y su default en el perfil test es
 * {@code false}.</p>
 */
@SpringBootTest(properties = "manti.notificaciones.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PasswordResetApiTest {

    private static final String PASSWORD = "secreto123";
    private static final String PASSWORD_NUEVA = "claveNueva456";
    private static final String FORGOT = "/api/v1/auth/password/forgot";
    private static final String RESET = "/api/v1/auth/password/reset";
    private static final Pattern TOKEN_EN_ENLACE = Pattern.compile("token=([A-Za-z0-9_-]+)");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private EmailNotificadorPort correo;

    /** Borra los usuarios de prueba (tokens y refresh caen en cascada). */
    @AfterEach
    void limpiarUsuariosCreados() {
        jdbc.update("DELETE FROM usuarios WHERE email LIKE 'it-%@example.com'");
    }

    // ------------------------------------------------------------------
    // forgot
    // ------------------------------------------------------------------

    @Test
    void forgot_conEmailInexistente_devuelve202SinEnviarCorreo() throws Exception {
        mockMvc.perform(post(FORGOT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"no-existe-%s@example.com"}
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));

        verifyNoInteractions(correo);
    }

    @Test
    void forgot_conEmailExistente_devuelve202YEnviaEnlaceConElToken() throws Exception {
        String email = emailNuevo();
        registrar(email);

        mockMvc.perform(post(FORGOT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s"}
                                """.formatted(email)))
                .andExpect(status().isAccepted());

        String token = tokenDelEnlace(email);
        // El token vive SÓLO en el email: en BD sólo está su hash SHA-256.
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM password_reset_tokens WHERE token_hash = ?",
                Integer.class, sha256(token)))
                .as("en BD sólo se guarda el hash del token, nunca el token en claro")
                .isEqualTo(1);
    }

    @Test
    void forgot_conCuentaGoogleSinPassword_devuelve202SinEnviar() throws Exception {
        String email = emailNuevo();
        crearCuentaGoogle(email);

        mockMvc.perform(post(FORGOT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s"}
                                """.formatted(email)))
                .andExpect(status().isAccepted());

        // Cuenta Google-only (password_hash NULL): responde igual pero no envía.
        verifyNoInteractions(correo);
    }

    /** Cooldown (revisión del PR #64): con un enlace vigente no se emite otro. */
    @Test
    void forgot_conEnlaceVigente_noReenviaYElPrimeroSigueCanjeable() throws Exception {
        String email = emailNuevo();
        registrar(email);
        String token = pedirEnlace(email);

        // Segundo forgot con el primer enlace aún vigente: mismo 202, sin envío
        // y sin borrar el enlace que el usuario todavía no ha usado.
        mockMvc.perform(post(FORGOT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s"}
                                """.formatted(email)))
                .andExpect(status().isAccepted());
        verify(correo, times(1)).enviar(anyString(), anyString(), anyString());

        // El primer token no se borró: sigue canjeable.
        mockMvc.perform(post(RESET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"%s"}
                                """.formatted(token, PASSWORD_NUEVA)))
                .andExpect(status().isNoContent());
    }

    /** Sin enumeración: la respuesta para una cuenta real y para una inventada es la MISMA. */
    @Test
    void forgot_respuestaIdéntica_paraCuentaExistenteYNoExistente() throws Exception {
        String existente = emailNuevo();
        registrar(existente);

        String inexistente = "no-existe-" + UUID.randomUUID() + "@example.com";

        MvcResult conCuenta = mockMvc.perform(post(FORGOT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s"}
                                """.formatted(existente)))
                .andExpect(status().isAccepted())
                .andReturn();

        MvcResult sinCuenta = mockMvc.perform(post(FORGOT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s"}
                                """.formatted(inexistente)))
                .andExpect(status().isAccepted())
                .andReturn();

        assertThat(conCuenta.getResponse().getStatus())
                .isEqualTo(sinCuenta.getResponse().getStatus());
        assertThat(conCuenta.getResponse().getContentAsString())
                .as("cuerpo idéntico: no revela si la cuenta existe")
                .isEqualTo(sinCuenta.getResponse().getContentAsString());
        assertThat(conCuenta.getResponse().getContentAsString()).isEmpty();
    }

    /**
     * Issue #45 — el debug del "cuenta inexistente" no debe dejar el email
     * completo en el log (sólo la máscara {@code n***@dominio}).
     */
    @Test
    void forgot_conEmailInexistente_elLogNoContieneElEmailCompleto() throws Exception {
        String email = "no-existe-" + UUID.randomUUID() + "@example.com";
        Logger logger = (Logger) LoggerFactory.getLogger(PasswordResetService.class);
        Level nivelAnterior = logger.getLevel();
        ListAppender<ILoggingEvent> registro = new ListAppender<>();
        registro.start();
        logger.setLevel(Level.DEBUG);
        logger.addAppender(registro);
        try {
            mockMvc.perform(post(FORGOT)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"email":"%s"}
                                    """.formatted(email)))
                    .andExpect(status().isAccepted());

            assertThat(registro.list)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .isNotEmpty()
                    .anySatisfy(mensaje -> assertThat(mensaje).contains("cuenta inexistente"))
                    .allSatisfy(mensaje -> assertThat(mensaje).doesNotContain(email));
        } finally {
            logger.detachAppender(registro);
            logger.setLevel(nivelAnterior);
        }
    }

    /** El proveedor de email caído no cambia la respuesta: sigue siendo 202. */
    @Test
    void forgot_conFallaDelProveedorDeEmail_devuelveIgual202() throws Exception {
        String email = emailNuevo();
        registrar(email);
        doThrow(NotificacionException.definitiva("Brevo rechazó la petición (HTTP 400)"))
                .when(correo).enviar(anyString(), anyString(), anyString());

        mockMvc.perform(post(FORGOT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s"}
                                """.formatted(email)))
                .andExpect(status().isAccepted());
    }

    @Test
    void forgot_conEmailMalFormado_devuelve400ConErrores() throws Exception {
        mockMvc.perform(post(FORGOT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"esto-no-es-un-email"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[0].field").value("email"));
    }

    // ------------------------------------------------------------------
    // reset
    // ------------------------------------------------------------------

    @Test
    void reset_conTokenValido_devuelve204YLaPasswordNuevaHaceLogin() throws Exception {
        String email = emailNuevo();
        registrar(email);
        String token = pedirEnlace(email);

        mockMvc.perform(post(RESET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"%s"}
                                """.formatted(token, PASSWORD_NUEVA)))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        // La password nueva entra…
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD_NUEVA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());

        // …y la vieja ya no.
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Credenciales incorrectas"));
    }

    @Test
    void reset_revocaTodaLaFamiliaDeRefreshTokens() throws Exception {
        String email = emailNuevo();
        // Login (cookie 1) + refresh (cookie 2): dos tokens vivos de la misma familia.
        CookieFamily familia = registrarYRefrescar(email);
        String token = pedirEnlace(email);

        mockMvc.perform(post(RESET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"%s"}
                                """.formatted(token, PASSWORD_NUEVA)))
                .andExpect(status().isNoContent());

        // El refresh vigente (nunca usado antes de resetear) ya no vale.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(familia.refrescada())
                        .header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isUnauthorized());

        // …ni el anterior (rotado, pero revocado por la familia completa).
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(familia.original())
                        .header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isUnauthorized());
    }

    /**
     * Issue #145 — el residuo del PR #137 ya NO existe: tras un reset y un
     * relogin RÁPIDO, la sesión nueva nace en OTRA {@code family_id}, así que
     * NO cuenta como sucesor de la rotación replayada y la ventana de gracia
     * DENIEGA. El reuso fuera de gracia cierra la familia completa y devuelve
     * 401 (antes de family_id este test asertaba 200: cualquier sesión creada
     * tras la rotación valía como sucesor y el replay se perdonaba).
     */
    @Test
    void reset_yReloginRapido_replayDelTokenRotado_enLaVentana_devuelve401() throws Exception {
        String email = emailNuevo();
        // A rota a B (rotated_at = T0) y B queda activa, ambas en la familia F1.
        CookieFamily familia = registrarYRefrescar(email);

        // Reset de contraseña: revoca TODA la familia (A y B).
        String token = pedirEnlace(email);
        mockMvc.perform(post(RESET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"%s"}
                                """.formatted(token, PASSWORD_NUEVA)))
                .andExpect(status().isNoContent());

        // Relogin inmediato: emite C en una familia NUEVA (F2), creado
        // después de T0 y activo — pero ya no es sucesor de A.
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD_NUEVA)))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForList(
                "SELECT DISTINCT family_id FROM refresh_tokens "
                        + "WHERE usuario_id = (SELECT id FROM usuarios WHERE email = ?)",
                UUID.class, email))
                .as("el relogin abre una familia NUEVA: F1 (A y B) y F2 (C)")
                .hasSize(2);

        // Replay de A dentro de la ventana: la familia F1 no tiene sucesor
        // vivo (C es de F2) → la gracia deniega y el reuso cierra la sesión.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(familia.original())
                        .header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void reset_tokenReusado_devuelve400ConTokenInvalido() throws Exception {
        String email = emailNuevo();
        registrar(email);
        String token = pedirEnlace(email);

        mockMvc.perform(post(RESET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"%s"}
                                """.formatted(token, PASSWORD_NUEVA)))
                .andExpect(status().isNoContent());

        // Un solo uso: el mismo enlace otra vez → 400 token-invalido.
        mockMvc.perform(post(RESET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"otraClave789"}
                                """.formatted(token)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(
                        "https://api.manti.dev/problems/token-invalido"))
                .andExpect(jsonPath("$.title").value("Token inválido"));
    }

    @Test
    void reset_tokenExpirado_devuelve400ConTokenInvalido() throws Exception {
        String email = emailNuevo();
        registrar(email);
        String token = pedirEnlace(email);
        // Fixture: envejece el token por encima del TTL de 15 minutos.
        jdbc.update("UPDATE password_reset_tokens SET expires_at = now() - interval '1 minute' "
                        + "WHERE usuario_id = (SELECT id FROM usuarios WHERE email = ?)",
                email);

        mockMvc.perform(post(RESET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"%s"}
                                """.formatted(token, PASSWORD_NUEVA)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(
                        "https://api.manti.dev/problems/token-invalido"));
    }

    @Test
    void reset_tokenInexistente_devuelve400ConTokenInvalido() throws Exception {
        mockMvc.perform(post(RESET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"token-que-nunca-se-emitio","password":"%s"}
                                """.formatted(PASSWORD_NUEVA)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(
                        "https://api.manti.dev/problems/token-invalido"));
    }

    /** Bajo (revisión del PR #64): cuenta desactivada tras emitir el enlace. */
    @Test
    void reset_conCuentaDesactivada_devuelve400YNoCambiaElPassword() throws Exception {
        String email = emailNuevo();
        registrar(email);
        String token = pedirEnlace(email);
        // Se desactiva la cuenta DESPUÉS de tener el enlace válido.
        jdbc.update("UPDATE usuarios SET activo = false WHERE email = ?", email);

        mockMvc.perform(post(RESET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"%s"}
                                """.formatted(token, PASSWORD_NUEVA)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(
                        "https://api.manti.dev/problems/token-invalido"));

        // El password no rotó: la vieja sigue siendo la válida.
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD_NUEVA)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void reset_passwordDebil_devuelve400ConErrores() throws Exception {
        mockMvc.perform(post(RESET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"cualquiera","password":"1234567"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("password"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private record CookieFamily(Cookie original, Cookie refrescada) {
    }

    private String emailNuevo() {
        return "it-" + UUID.randomUUID() + "@example.com";
    }

    private MvcResult registrar(String email) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Ana Test","email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isAccepted())
                .andReturn();
    }

    /**
     * El registro ya no emite sesión (anti-enumeración, deuda #4): la cookie
     * de refresh sale del LOGIN con las mismas credenciales.
     */
    private CookieFamily registrarYRefrescar(String email) throws Exception {
        registrar(email);
        Cookie original = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("refresh_token");
        assertThat(original).isNotNull();
        Cookie refrescada = mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(original)
                        .header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("refresh_token");
        assertThat(refrescada).isNotNull();
        assertThat(refrescada.getValue()).isNotEqualTo(original.getValue());
        return new CookieFamily(original, refrescada);
    }

    /** Pide el enlace y devuelve el token que sólo viaja en el email. */
    private String pedirEnlace(String email) throws Exception {
        mockMvc.perform(post(FORGOT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s"}
                                """.formatted(email)))
                .andExpect(status().isAccepted());
        return tokenDelEnlace(email);
    }

    private String tokenDelEnlace(String email) {
        ArgumentCaptor<String> asunto = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> html = ArgumentCaptor.forClass(String.class);
        verify(correo).enviar(eq(email), asunto.capture(), html.capture());
        assertThat(asunto.getValue()).isNotBlank();
        Matcher matcher = TOKEN_EN_ENLACE.matcher(html.getValue());
        assertThat(matcher.find())
                .as("el email debe contener el enlace /restablecer?token=<opaco>")
                .isTrue();
        assertThat(html.getValue()).contains("/restablecer?token=");
        assertThat(html.getValue())
                .as("el TTL del enlace se deriva de auth.password-reset.ttl (15m por defecto), "
                        + "no está hardcodeado en el cuerpo")
                .contains("caduca en 15 minutos");
        return matcher.group(1);
    }

    private void crearCuentaGoogle(String email) {
        jdbc.update("INSERT INTO usuarios (email, password_hash, nombre, google_id, rol, activo, "
                        + "email_verificado) VALUES (?, NULL, 'Cuenta Google', ?, 'USER', true, true)",
                email, "g-" + UUID.randomUUID());
    }

    private static String sha256(String valor) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of()
                    .formatHex(digest.digest(valor.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
