package es.manti.usuarios.api;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Flujo completo de la FASE 1 con MockMvc contra PostgreSQL real:
 * registro → login → me → refresh (rotación) → logout, más los caminos de error.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthFlowTest {

    private static final String PASSWORD = "secreto123";
    private static final String CABECERA_CSRF = "X-Requested-With";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    /** Borra los usuarios de prueba (los refresh tokens caen en cascada). */
    @AfterEach
    void limpiarUsuariosCreados() {
        jdbc.update("DELETE FROM usuarios WHERE email LIKE 'it-%@example.com'");
    }

    @Test
    void flujoCompleto_registrar_login_me_refresh_conRotacion_y_logout_devuelve200() throws Exception {
        String email = emailNuevo();

        // 1) Registro (202 genérico, sin sesión) + login con las mismas credenciales
        Sesion registro = registrar(email);

        // 2) Login con las credenciales correctas
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.user.email").value(email))
                .andExpect(jsonPath("$.user.rol").value("USER"))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("refresh_token=")))
                .andReturn();
        Sesion sesionLogin = sesionDesde(login);

        // 3) GET /me con el access token (Bearer)
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + registro.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.nombre").value("Ana Test"))
                .andExpect(jsonPath("$.rol").value("USER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        // 4) Refresh: rota la cookie y devuelve un access token nuevo
        MvcResult refresh = mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(registro.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("refresh_token=")))
                .andReturn();
        Sesion refrescada = sesionDesde(refresh);
        assertThat(refrescada.accessToken()).isNotEqualTo(sesionLogin.accessToken());
        assertThat(refrescada.refreshCookie().getValue())
                .isNotEqualTo(registro.refreshCookie().getValue());

        // 5) Reutilizar el refresh ya rotado → 401 (rotación + detección de reuso).
        //    La ventana de gracia (issue #16) perdonaría un reuso INSTANTÁNEO
        //    de una rotación reciente, así que se envejece la rotación para
        //    ejercitar el reuso "de verdad" (fuera de ventana).
        envejecerRotaciones(email);
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(registro.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isUnauthorized());

        // 6) Logout: borra la cookie y revoca el refresh
        mockMvc.perform(post("/api/v1/auth/logout")
                        .cookie(refrescada.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")));

        // 7) El refresh deslogueado ya no sirve
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(refrescada.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void login_conPasswordIncorrecta_devuelve401ConProblemDetail() throws Exception {
        String email = emailNuevo();
        registrar(email);

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"clave-incorrecta-1"}
                                """.formatted(email)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("No autenticado"))
                .andExpect(jsonPath("$.detail").value("Credenciales incorrectas"));
    }

    @Test
    void login_conUsuarioInexistente_devuelve401ConMensajeGenerico() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"no-existe@example.com","password":"clave-incorrecta-1"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Credenciales incorrectas"));
    }

    @Test
    void refresh_conCookieInvalida_devuelve401() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie("refresh_token", "token-que-no-existe"))
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void refresh_reusoDeTokenRotado_revocaLaSesionCompleta() throws Exception {
        String email = emailNuevo();
        Sesion registro = registrar(email);

        // Rota el refresh original: queda revocado y se emite uno nuevo
        Sesion refrescada = sesionDesde(mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(registro.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isOk())
                .andReturn());

        // Fuera de la ventana de gracia (issue #16): un reuso INSTANTÁNEO de
        // una rotación reciente se perdona a propósito (dos pestañas); aquí se
        // envejece la rotación para ejercitar el reuso malicioso de verdad,
        // que sigue revocando la familia completa.
        envejecerRotaciones(email);

        // Reuso del refresh antiguo: 401 y, además, revoca TODA la familia
        // (la revocación debe persistir aunque la transacción haga rollback)
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(registro.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isUnauthorized());

        // El refresh recién emitido (nunca tocado) TAMBIÉN devuelve 401:
        // la sesión entera quedó cerrada por el reuso.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(refrescada.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isUnauthorized());
    }

    /**
     * Issue #145 — propagación de {@code family_id}: el sucesor de una
     * rotación HEREDA la familia del token que cae (registro y refresh
     * quedan en la misma familia) y un login nuevo abre familia distinta.
     * Sólo así la ventana de gracia puede separar la segunda pestaña (misma
     * familia) de un relogin posterior (otra familia).
     */
    @Test
    void refresh_propagaLaFamiliaDelTokenRotado_yLoginNuevoAbreFamiliaNueva() throws Exception {
        String email = emailNuevo();
        Sesion registro = registrar(email);
        assertThat(familiasDe(email))
                .as("el registro nace con UNA sola familia")
                .hasSize(1);

        // Rotación A → B: el sucesor debe quedar en la MISMA familia.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(registro.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isOk());
        assertThat(familiasDe(email))
                .as("rotar no cambia de familia: A y B comparten family_id")
                .hasSize(1);

        // Login nuevo (otro dispositivo / relogin): familia NUEVA.
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isOk());
        assertThat(familiasDe(email))
                .as("un login NO rotado abre una segunda familia")
                .hasSize(2);
    }

    /**
     * Review de seguridad PR #137 (Bajo): logout y replay del token rotado
     * DENTRO de la ventana. El logout revoca sólo el token vigente (decisión
     * de producto, no familiar), así que el token rotado se queda sin
     * sucesor ACTIVO de su familia: la gracia DENIEGA, el reuso devuelve
     * 401 y cierra la familia entera.
     */
    @Test
    void logout_replayDelTokenRotadoDentroDeLaVentana_devuelve401() throws Exception {
        String email = emailNuevo();
        Sesion registro = registrar(email);

        // A → B (rotación en T0); B queda activa.
        Sesion refrescada = sesionDesde(mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(registro.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isOk())
                .andReturn());

        // Logout con la sesión vigente: sólo B cae (logout por-dispositivo).
        mockMvc.perform(post("/api/v1/auth/logout")
                        .cookie(refrescada.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isNoContent());

        // Replay de A DENTRO de la ventana: el sucesor de la rotación (B)
        // murió en el logout → la gracia no aplica, 401.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(registro.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isUnauthorized());

        // El reuso detectado revoca la familia: B ya no sirve tampoco.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(refrescada.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isUnauthorized());
    }

    /**
     * Issue #16 — ventana de gracia de la rotación: la segunda pestaña que
     * presenta el token recién rotado NO debe matar la sesión de la primera.
     * Las tres comprobaciones juntas distinguen "gracia" de "familia
     * revocada": si la gracia revocara la familia (o no existiera), el
     * refresh de la pestaña 1 o el de la pestaña 2 devolverían 401.
     */
    @Test
    void refresh_conTokenYaRotado_enVentanaDeGracia_noRevocaLaSesion() throws Exception {
        String email = emailNuevo();
        Sesion registro = registrar(email);

        // 1) La pestaña 1 rota el token original (A → B).
        Sesion pestana1 = sesionDesde(mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(registro.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isOk())
                .andReturn());

        // 2) La pestaña 2 presenta A, que la pestaña 1 acaba de rotar: la
        //    ventana de gracia lo perdona y emite una sesión NUEVA (C) sin
        //    tocar la familia.
        Sesion pestana2 = sesionDesde(mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(registro.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(pestana2.refreshCookie().getValue())
                .as("la pestaña 2 recibe su propia cookie de sesión")
                .isNotEqualTo(registro.refreshCookie().getValue());

        // 3) La sesión de la pestaña 1 SIGUE VIVA: B rota con normalidad.
        //    (Si la gracia hubiera revocado la familia, B ya estaría muerto.)
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(pestana1.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isOk());

        // 4) Y la de la pestaña 2 también: C rota con normalidad.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(pestana2.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isOk());
    }

    @Test
    void refresh_sinCabeceraXRequestedWith_devuelve403() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie("refresh_token", "cualquiera")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(containsString("X-Requested-With")));
    }

    @Test
    void refresh_conPathParamsSinCabeceraXRequestedWith_devuelve403() throws Exception {
        // Regresión de seguridad: ';params' no evade la protección CSRF de /refresh.
        mockMvc.perform(post("/api/v1/auth/refresh;x")
                        .cookie(new Cookie("refresh_token", "cualquiera")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(containsString("X-Requested-With")));
    }

    @Test
    void logout_invalidaLaSesionDelNavegador() throws Exception {
        String email = emailNuevo();
        Sesion sesion = registrar(email);
        MockHttpSession navegador = new MockHttpSession();

        mockMvc.perform(post("/api/v1/auth/logout")
                        .session(navegador)
                        .cookie(sesion.refreshCookie())
                        .header(CABECERA_CSRF, "XMLHttpRequest"))
                .andExpect(status().isNoContent());

        // Sin sesión fantasma: el flujo JWT no necesita JSESSIONID
        assertThat(navegador.isInvalid()).isTrue();
    }

    @Test
    void logout_sinCabeceraXRequestedWith_devuelve403() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout")
                        .cookie(new Cookie("refresh_token", "cualquiera")))
                .andExpect(status().isForbidden());
    }

    /** Contrato RFC 9457 del entry point de seguridad (401) — PR #60, revisión. */
    @Test
    void me_sinToken_devuelve401ConContratoProblemDetail() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("Bearer")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(
                        "https://api.manti.dev/problems/no-autenticado"))
                .andExpect(jsonPath("$.title").value("No autenticado"));
    }

    /** Contrato RFC 9457 del access denied handler (403): USER contra ruta ADMIN. */
    @Test
    void endpointAdmin_conTokenDeUsuario_devuelve403ConContratoProblemDetail() throws Exception {
        Sesion sesion = registrar(emailNuevo());

        mockMvc.perform(get("/api/v1/admin/profesionales")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sesion.accessToken()))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(
                        "https://api.manti.dev/problems/acceso-denegado"))
                .andExpect(jsonPath("$.title").value("Acceso denegado"));
    }

    @Test
    void rutaInexistente_conTokenDevuelve404ProblemDetail() throws Exception {
        Sesion sesion = registrar(emailNuevo());

        mockMvc.perform(get("/api/v1/inmuebles/999")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sesion.accessToken()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("No encontrado"));
    }

    @Test
    void login_conContentTypeTextPlain_devuelve415() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("email=ana@example.com"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Tipo de contenido no soportado"));
    }

    @Test
    void apiDocs_sinToken_devuelve200() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login']").exists());
    }

    @Test
    void me_conTokenFalso_devuelve401() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token-falso"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void register_conPasswordCorta_devuelve400ConErrors() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Ana","email":"corto@example.com","password":"1234567"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[0].field").value("password"));
    }

    @Test
    void register_emailDuplicado_devuelve202GenericoSinSesion() throws Exception {
        String email = emailNuevo();
        registrar(email);

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Otra Persona","email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.mensaje").isString())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void oauth2_token_conCodigoInvalido_devuelve401() throws Exception {
        mockMvc.perform(post("/api/v1/auth/oauth2/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"codigo-que-no-existe"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail")
                        .value("Código de autenticación inválido o caducado"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private record Sesion(String accessToken, Cookie refreshCookie) {
    }

    /**
     * Envejece las rotaciones del usuario 60 s (issue #16): fuera de la
     * ventana de gracia de 15 s, el reuso del token rotado vuelve a ser
     * reuso "de verdad" y debe revocar la familia.
     */
    private void envejecerRotaciones(String email) {
        jdbc.update("UPDATE refresh_tokens SET rotated_at = NOW() - INTERVAL '60 seconds' "
                        + "WHERE rotated_at IS NOT NULL "
                        + "AND usuario_id = (SELECT id FROM usuarios WHERE email = ?)", email);
    }

    /** Familias de rotación distintas del usuario (issue #145). */
    private List<UUID> familiasDe(String email) {
        return jdbc.queryForList(
                "SELECT DISTINCT family_id FROM refresh_tokens "
                        + "WHERE usuario_id = (SELECT id FROM usuarios WHERE email = ?)",
                UUID.class, email);
    }

    private String emailNuevo() {
        return "it-" + UUID.randomUUID() + "@example.com";
    }

    /**
     * Registro (SIEMPRE 202 genérico sin sesión: anti-enumeración, deuda #4)
     * + login con las MISMAS credenciales para obtener la sesión.
     */
    private Sesion registrar(String email) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Ana Test","email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.mensaje").isString())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value(email))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("refresh_token=")))
                .andReturn();
        return sesionDesde(login);
    }

    private Sesion sesionDesde(MvcResult resultado) throws Exception {
        String accessToken = JsonPath.read(resultado.getResponse().getContentAsString(), "$.accessToken");
        Cookie refresh = resultado.getResponse().getCookie("refresh_token");
        assertThat(refresh).as("cookie refresh_token presente").isNotNull();
        return new Sesion(accessToken, refresh);
    }
}
