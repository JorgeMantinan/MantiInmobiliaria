package es.manti.usuarios.api;

import com.jayway.jsonpath.JsonPath;
import es.manti.usuarios.domain.UsuarioRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Registro de usuarios: 202 con respuesta idéntica exista o no el email
 * (anti-enumeración, deuda técnica #4), carrera de la UNIQUE
 * {@code uq_usuarios_email} y documentación springdoc del nuevo contrato.
 *
 * <p>Replica el patrón ya probado en el registro de profesionales
 * (PR #133 / issue #46).</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RegistroAntiEnumeracionApiTest {

    private static final String RUTA = "/api/v1/auth/register";
    private static final String PASSWORD = "secreto123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    /** Sólo para simular la carrera del alta (el resto llama al real). */
    @MockitoSpyBean
    private UsuarioRepository usuarios;

    @AfterEach
    void limpiarFixtures() {
        jdbc.update("DELETE FROM usuarios WHERE email LIKE 'it-reg-anti-%@example.com'");
    }

    @Test
    void registrar_usuarioValido_devuelve202SinSesionNiCookie() throws Exception {
        String email = emailNuevo();

        MvcResult resultado = mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(email)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.mensaje").isString())
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn();

        assertThat(resultado.getResponse().getContentAsString())
                .contains("Registro recibido");
        assertThat(contarFilas(email)).isEqualTo(1);
    }

    /** Deuda #4: el 409 que permitía enumerar emails deja de existir. */
    @Test
    void registrar_emailYaRegistrado_devuelveLaMismaRespuestaQueUnAltaNueva() throws Exception {
        String email = emailNuevo();

        MvcResult primera = mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(email)))
                .andExpect(status().isAccepted())
                .andReturn();

        MvcResult segunda = mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(email)))
                .andExpect(status().isAccepted())
                .andReturn();

        assertMismaRespuesta(primera, segunda);
        assertThat(contarFilas(email))
                .as("el repetido no crea una segunda fila ni pisa la existente")
                .isEqualTo(1);
    }

    /**
     * Carrera entre {@code existsByEmail} y el INSERT: la UNIQUE
     * {@code uq_usuarios_email} choca y la respuesta tiene que ser la MISMA
     * que la de un duplicado normal (antes, un 409 distinguible).
     */
    @Test
    void registrar_carreraConAltaExistente_devuelveElMismo202() throws Exception {
        String email = emailNuevo();
        // La otra petición YA commiteó, pero ésta pasa la comprobación (carrera)
        mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(email)))
                .andExpect(status().isAccepted());
        doReturn(false).when(usuarios).existsByEmail(anyString());

        MvcResult carrera = mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(email)))
                .andExpect(status().isAccepted())
                .andReturn();

        MvcResult nueva = mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(emailNuevo())))
                .andExpect(status().isAccepted())
                .andReturn();

        assertMismaRespuesta(carrera, nueva);
        assertThat(contarFilas(email)).isEqualTo(1);
    }

    /**
     * La carrera se reconoce también por el SQLSTATE 23505
     * ({@code unique_violation}) cuando el mensaje NO menciona la constraint:
     * misma respuesta 202 que un alta nueva.
     */
    @Test
    void registrar_carreraConSqlState23505_devuelveElMismo202() throws Exception {
        MvcResult referencia = mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(emailNuevo())))
                .andExpect(status().isAccepted())
                .andReturn();

        doThrow(new DataIntegrityViolationException(
                        "insert into usuarios (email, ...) values ($1, ...)",
                        new SQLException("duplicate key value violates unique constraint "
                                + "\"otra_unica_distinta\"", "23505")))
                .when(usuarios).save(any());

        MvcResult carrera = mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(emailNuevo())))
                .andExpect(status().isAccepted())
                .andReturn();

        assertMismaRespuesta(referencia, carrera);
    }

    /**
     * Fija el diseño ante una violación que NO es el email (otro mensaje y
     * otro SQLSTATE): NO se confunde con un duplicado, se propaga y el advice
     * GLOBAL de {@code shared} responde el 409 genérico de integridad — nunca
     * un 409 de "email ya registrado" (que ya no existe) ni un 500.
     */
    @Test
    void registrar_violacionDeIntegridadNoReconocida_devuelve409GenericoDeIntegridad()
            throws Exception {
        doThrow(new DataIntegrityViolationException(
                        "check constraint \"ck_usuarios_credencial\" violated",
                        new SQLException("violates check constraint \"ck_usuarios_credencial\"",
                                "23514")))
                .when(usuarios).save(any());

        mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(emailNuevo())))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type")
                        .value("https://api.manti.dev/problems/conflicto-integridad"))
                .andExpect(jsonPath("$.title").value("Conflicto"));
    }

    @Test
    void registrar_emailInvalido_devuelve400ConErrors() throws Exception {
        mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("sin-arroba")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("email"));
    }

    @Test
    void registrar_passwordCorta_devuelve400ConErrors() throws Exception {
        mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Ana Test","email":"%s","password":"1234567"}
                                """.formatted(emailNuevo())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("password"));
    }

    // ------------------------------------------------------------------
    // Documentación (springdoc): el contrato YA no tiene 201 ni un 409 de
    // "email ya registrado"; sólo queda el 409 genérico de integridad
    // ------------------------------------------------------------------

    @Test
    void apiDocs_registro_documenta202Y409GenericoSin409DeEmail() throws Exception {
        MvcResult resultado = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.paths['/api/v1/auth/register'].post.responses['202']").exists())
                .andExpect(jsonPath(
                        "$.paths['/api/v1/auth/register'].post.responses['409']").exists())
                .andExpect(jsonPath(
                        "$.paths['/api/v1/auth/register'].post.responses['201']")
                        .doesNotExist())
                .andReturn();

        String descripcion409 = JsonPath.read(resultado.getResponse().getContentAsString(),
                "$.paths['/api/v1/auth/register'].post.responses['409'].description");
        assertThat(descripcion409)
                .as("el 409 documentado es el genérico de integridad, nunca el de email ya registrado")
                .doesNotContainIgnoringCase("ya está registrado")
                .doesNotContainIgnoringCase("email ya");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /**
     * Misma respuesta en status, cuerpo Y cabeceras: el registro no puede
     * distinguirse por un content-type distinto ni por una cookie/location
     * que sólo aparezca cuando el email ya existía.
     */
    private static void assertMismaRespuesta(MvcResult primera, MvcResult segunda)
            throws Exception {
        assertThat(segunda.getResponse().getStatus())
                .isEqualTo(primera.getResponse().getStatus());
        assertThat(segunda.getResponse().getContentAsString())
                .as("cuerpo idéntico: no revela si el email ya estaba registrado")
                .isEqualTo(primera.getResponse().getContentAsString());
        assertThat(segunda.getResponse().getContentType())
                .as("content-type idéntico")
                .isEqualTo(primera.getResponse().getContentType());
        for (MockHttpServletResponse respuesta : List.of(primera.getResponse(), segunda.getResponse())) {
            assertThat(respuesta.getHeader(HttpHeaders.SET_COOKIE))
                    .as("sin Set-Cookie: el registro nunca emite sesión")
                    .isNull();
            assertThat(respuesta.getHeader(HttpHeaders.LOCATION))
                    .as("sin Location: nada que localizar según la existencia")
                    .isNull();
        }
    }

    private static String emailNuevo() {
        return "it-reg-anti-" + UUID.randomUUID() + "@example.com";
    }

    private static String cuerpo(String email) {
        return """
                {"nombre":"Ana Test","email":"%s","password":"%s"}
                """.formatted(email, PASSWORD);
    }

    private int contarFilas(String email) {
        Integer total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM usuarios WHERE email = ?", Integer.class, email);
        return total == null ? 0 : total;
    }
}
