package es.manti.profesionales;

import com.jayway.jsonpath.JsonPath;
import es.manti.profesionales.domain.ProfesionalRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Registro PÚBLICO de profesionales: 202 con respuesta idéntica exista o no
 * el email (anti-enumeración, issue #46), validación de los gremios (1..8 y
 * existentes) y documentación springdoc del nuevo contrato.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProfesionalRegistroApiTest {

    private static final String RUTA = "/api/v1/profesionales/registro";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    /** Sólo para simular la carrera del alta (el resto llama al real). */
    @MockitoSpyBean
    private ProfesionalRepository profesionales;

    @AfterEach
    void limpiarFixtures() {
        jdbc.update("DELETE FROM profesionales WHERE email LIKE 'it-pro-%@example.com'");
    }

    @Test
    void registrar_profesionalValido_devuelve202YSeCreaLaFilaPendiente() throws Exception {
        String email = "it-pro-uno@example.com";
        MvcResult resultado = mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(email)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.mensaje").isString())
                .andReturn();

        long id = idDe(email);
        List<String> gremios = jdbc.queryForList(
                "SELECT g.slug FROM profesional_gremio pg JOIN gremios g ON g.id = pg.gremio_id "
                        + "WHERE pg.profesional_id = ? ORDER BY g.slug", String.class, id);
        assertThat(gremios).containsExactly("albañil", "fontanero");
        assertThat(estadoDe(id)).isEqualTo("PENDIENTE");
        assertThat(resultado.getResponse().getContentAsString()).contains("Registro recibido");
    }

    /** Issue #46: el 409 que permitía enumerar emails deja de existir. */
    @Test
    void registrar_emailYaRegistrado_devuelveLaMismaRespuestaQueUnAltaNueva() throws Exception {
        String email = "it-pro-dup-" + UUID.randomUUID() + "@example.com";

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

        assertThat(segunda.getResponse().getStatus())
                .isEqualTo(primera.getResponse().getStatus());
        assertThat(segunda.getResponse().getContentAsString())
                .as("cuerpo idéntico: no revela si el email ya estaba registrado")
                .isEqualTo(primera.getResponse().getContentAsString());

        Integer filas = jdbc.queryForObject(
                "SELECT COUNT(*) FROM profesionales WHERE email = ?", Integer.class, email);
        assertThat(filas).as("el repetido no crea una segunda fila").isEqualTo(1);
    }

    /**
     * Carrera entre {@code existeEmail} y el INSERT: la UNIQUE
     * {@code uq_profesionales_email} choca y la respuesta tiene que ser la
     * MISMA que la de un duplicado normal (antes, un 409 distinguible).
     */
    @Test
    void registrar_carreraConAltaExistente_devuelveElMismo202() throws Exception {
        String email = "it-pro-carrera-" + UUID.randomUUID() + "@example.com";
        FixturesProfesionales.profesional(jdbc, email, "PENDIENTE", "fontanero");
        // La otra petición YA commiteó, pero ésta pasa la comprobación (carrera)
        doReturn(false).when(profesionales).existeEmail(anyString());

        MvcResult carrera = mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(email)))
                .andExpect(status().isAccepted())
                .andReturn();

        MvcResult nueva = mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("it-pro-nuevo-" + UUID.randomUUID() + "@example.com")))
                .andExpect(status().isAccepted())
                .andReturn();

        assertThat(carrera.getResponse().getContentAsString())
                .as("la carrera responde exactamente como un alta nueva")
                .isEqualTo(nueva.getResponse().getContentAsString());
        assertThat(contarFilas(email)).isEqualTo(1);
    }

    /**
     * La carrera se reconoce también por el SQLSTATE 23505
     * ({@code unique_violation}) cuando el mensaje NO menciona la constraint:
     * misma respuesta 202 que un alta nueva (review de seguridad).
     */
    @Test
    void registrar_carreraConSqlState23505_devuelveElMismo202() throws Exception {
        MvcResult referencia = mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("it-pro-ref-" + UUID.randomUUID() + "@example.com")))
                .andExpect(status().isAccepted())
                .andReturn();

        doThrow(new DataIntegrityViolationException(
                        "insert into profesionales (email) values ($1)",
                        new SQLException("duplicate key value violates unique constraint "
                                + "\"otra_unica_distinta\"", "23505")))
                .when(profesionales).guardar(any());

        MvcResult carrera = mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("it-pro-23505-" + UUID.randomUUID() + "@example.com")))
                .andExpect(status().isAccepted())
                .andReturn();

        assertThat(carrera.getResponse().getContentAsString())
                .as("el SQLSTATE 23505 se responde como el duplicado normal")
                .isEqualTo(referencia.getResponse().getContentAsString());
    }

    /**
     * Fija el diseño ante una violación que NO es el email (otro mensaje y
     * otro SQLSTATE): NO se confunde con un duplicado, se propaga y el advice
     * GLOBAL de {@code shared} responde el 409 genérico de integridad — nunca
     * el 409 de "email ya registrado" (que ya no existe) ni un 500.
     */
    @Test
    void registrar_violacionDeIntegridadNoReconocida_devuelve409GenericoDeIntegridad() throws Exception {
        doThrow(new DataIntegrityViolationException(
                        "check constraint \"ck_profesionales_estado\" violated",
                        new SQLException("violates check constraint \"ck_profesionales_estado\"",
                                "23514")))
                .when(profesionales).guardar(any());

        mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("it-pro-check-" + UUID.randomUUID() + "@example.com")))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type")
                        .value("https://api.manti.dev/problems/conflicto-integridad"))
                .andExpect(jsonPath("$.title").value("Conflicto"));
    }

    @Test
    void registrar_sinGremios_devuelve400ConErrors() throws Exception {
        mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("it-pro-sin@example.com").replaceFirst(
                                "\"gremios\": \\[[^]]*]", "\"gremios\": []")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validación fallida"))
                .andExpect(jsonPath("$.errors[0].field").value("gremios"));
    }

    /** El 400 de gremios tampoco depende de si el email ya estaba registrado. */
    @Test
    void registrar_gremioInvalido_devuelve400TambienConEmailYaRegistrado() throws Exception {
        String email = "it-pro-gremio-dup-" + UUID.randomUUID() + "@example.com";
        mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(email)))
                .andExpect(status().isAccepted());

        mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(email).replaceFirst(
                                "\"gremios\": \\[[^]]*]", "\"gremios\": [\"astronauta\"]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("gremios"));
    }

    @Test
    void registrar_conMasDeOchoGremios_devuelve400ConErrors() throws Exception {
        String gremios = "[\"fontanero\",\"albañil\",\"electricista\",\"carpintero\",\"maderista\","
                + "\"soldador\",\"pintor\",\"jardinero\",\"cerrajero\"]";

        mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("it-pro-nueve@example.com").replaceFirst(
                                "\"gremios\": \\[[^]]*]", "\"gremios\": " + gremios)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("gremios"));
    }

    @Test
    void registrar_conGremioInexistente_devuelve400GremioInexistente() throws Exception {
        mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("it-pro-gremio@example.com").replaceFirst(
                                "\"gremios\": \\[[^]]*]", "\"gremios\": [\"astronauta\"]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(
                        "https://api.manti.dev/problems/gremio-inexistente"))
                .andExpect(jsonPath("$.errors[0].field").value("gremios"));
    }

    @Test
    void registrar_getSinToken_devuelve401() throws Exception {
        // Sólo POST /api/v1/profesionales/registro es permitAll
        mockMvc.perform(get(RUTA))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void registrar_emailInvalido_devuelve400ConErrors() throws Exception {
        mockMvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("it-pro-mal@example.com").replaceFirst(
                                "\"email\": \"[^\"]+\"", "\"email\": \"sin-arroba\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("email"));
    }

    // ------------------------------------------------------------------
    // Documentación (springdoc): el contrato YA no tiene 409
    // ------------------------------------------------------------------

    @Test
    void apiDocs_registroProfesional_documenta202Sin409() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.paths['/api/v1/profesionales/registro'].post.responses['202']").exists())
                .andExpect(jsonPath(
                        "$.paths['/api/v1/profesionales/registro'].post.responses['409']")
                        .doesNotExist());
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String cuerpo(String email) {
        return """
                {
                  "nombre": "Fontaneria It",
                  "email": "%s",
                  "telefono": "611222333",
                  "municipio": "It-Alcalá",
                  "gremios": ["fontanero", "albañil"]
                }
                """.formatted(email);
    }

    private long idDe(String email) {
        return jdbc.queryForObject(
                "SELECT id FROM profesionales WHERE email = ?", Long.class, email);
    }

    private String estadoDe(long id) {
        return jdbc.queryForObject("SELECT estado FROM profesionales WHERE id = ?", String.class, id);
    }

    private int contarFilas(String email) {
        Integer total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM profesionales WHERE email = ?", Integer.class, email);
        return total == null ? 0 : total;
    }
}
