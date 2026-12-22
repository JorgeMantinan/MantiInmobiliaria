package es.manti.profesionales;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Panel de métricas del backoffice: 401 sin token, 403 sin rol ADMIN y 200
 * con los conteos IGUALES a los que la propia BD calcula con SQL (los tests
 * comparten la BD de suite, así que la verdad es el COUNT real, no un valor
 * fijo). Los tokens salen del login real (nada de @WithMockUser): se
 * comprueba la cadena de seguridad de verdad, igual que en
 * {@link AdminProfesionalApiTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminMetricasApiTest {

    private static final String PREFIJO_INMUEBLE = "it-metricas-inmueble";
    private static final String PASSWORD = "secreto123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private String emailNormal;
    private String tokenNormal;
    private String tokenAdmin;

    @BeforeEach
    void crearUsuarioNormal() throws Exception {
        emailNormal = "it-user-" + UUID.randomUUID() + "@example.com";
        registrarUsuario(emailNormal, "USER");
        tokenNormal = login(emailNormal);
    }

    @AfterEach
    void limpiarFixtures() {
        // Los outbox anclados a una solicitud cascade-borran con `limpiar`;
        // el inmueble no tiene FK: se borra por su prefijo it-.
        jdbc.update("DELETE FROM inmuebles WHERE titulo LIKE ?", PREFIJO_INMUEBLE + "%");
        FixturesProfesionales.limpiar(jdbc);
        // Cascada de alertas_busqueda y refresh_tokens por el usuario.
        jdbc.update("DELETE FROM usuarios WHERE email LIKE 'it-%@example.com'");
    }

    // ------------------------------------------------------------------
    // Autorización
    // ------------------------------------------------------------------

    @Test
    void obtener_sinToken_devuelve401() throws Exception {
        mockMvc.perform(get("/api/v1/admin/metricas"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void obtener_comoUsuarioNormal_devuelve403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/metricas")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenNormal))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Acceso denegado"));
    }

    // ------------------------------------------------------------------
    // GET /api/v1/admin/metricas
    // ------------------------------------------------------------------

    @Test
    void obtener_comoAdmin_devuelve200ConLosConteosRealesDeLaBase() throws Exception {
        // Solicitudes: 2 NUEVA y 1 CERRADA…
        FixturesProfesionales.solicitud(
                jdbc, "it-sol-met-1-" + UUID.randomUUID() + "@example.com");
        FixturesProfesionales.solicitud(
                jdbc, "it-sol-met-2-" + UUID.randomUUID() + "@example.com");
        long solicitudOrigen = FixturesProfesionales.solicitud(
                jdbc, "it-sol-met-3-" + UUID.randomUUID() + "@example.com");
        jdbc.update("UPDATE solicitudes SET estado = 'CERRADA' WHERE id = ?", solicitudOrigen);
        // …2 PENDIENTE / 1 ENVIADA / 1 FALLIDA en el outbox (cada fila exige
        // UN origen: aquí la solicitud recién creada)…
        insertarOutbox(solicitudOrigen, "PENDIENTE");
        insertarOutbox(solicitudOrigen, "PENDIENTE");
        insertarOutbox(solicitudOrigen, "ENVIADA");
        insertarOutbox(solicitudOrigen, "FALLIDA");
        // …1 inmueble vigente y 1 borrado lógicamente…
        long vigente = insertarInmueble();
        long eliminado = insertarInmueble();
        jdbc.update("UPDATE inmuebles SET eliminado_en = now() WHERE id = ?", eliminado);
        // …y 1 alerta activa + 1 pausada del usuario normal.
        long usuarioId = jdbc.queryForObject(
                "SELECT id FROM usuarios WHERE email = ?", Long.class, emailNormal);
        insertarAlerta(usuarioId, "it-metricas-activa", true);
        insertarAlerta(usuarioId, "it-metricas-pausada", false);

        String cuerpo = mockMvc.perform(get("/api/v1/admin/metricas")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generadoEn").exists())
                .andReturn().getResponse().getContentAsString();

        // La verdad la calcula la PROPIA BD con SQL: si un conteo apunta a la
        // tabla equivocada o filtra mal, el assert falla aunque haya fixtures.
        assertThat(campo(cuerpo, "notificacionesPendientes"))
                .isEqualTo(conteo("SELECT COUNT(*) FROM notificaciones_outbox "
                        + "WHERE estado = 'PENDIENTE'"));
        assertThat(campo(cuerpo, "notificacionesEnviadas"))
                .isEqualTo(conteo("SELECT COUNT(*) FROM notificaciones_outbox "
                        + "WHERE estado = 'ENVIADA'"));
        assertThat(campo(cuerpo, "notificacionesFallidas"))
                .isEqualTo(conteo("SELECT COUNT(*) FROM notificaciones_outbox "
                        + "WHERE estado = 'FALLIDA'"));
        assertThat(campo(cuerpo, "solicitudesNuevas"))
                .isEqualTo(conteo("SELECT COUNT(*) FROM solicitudes WHERE estado = 'NUEVA'"));
        assertThat(campo(cuerpo, "solicitudesCerradas"))
                .isEqualTo(conteo("SELECT COUNT(*) FROM solicitudes WHERE estado = 'CERRADA'"));
        assertThat(campo(cuerpo, "alertasActivas"))
                .isEqualTo(conteo("SELECT COUNT(*) FROM alertas_busqueda WHERE activa = true"));
        assertThat(campo(cuerpo, "inmueblesTotales"))
                .isEqualTo(conteo("SELECT COUNT(*) FROM inmuebles"));
        assertThat(campo(cuerpo, "inmueblesEliminados"))
                .isEqualTo(conteo("SELECT COUNT(eliminado_en) FROM inmuebles"));
        assertThat(campo(cuerpo, "usuariosTotales"))
                .isEqualTo(conteo("SELECT COUNT(*) FROM usuarios"));
    }

    @Test
    void obtener_comoAdmin_conBaseVaciaDeEsteTipo_devuelveLosConteosQueSiHay() throws Exception {
        // Sin fixtures: los campos existen y son números (contrato estable),
        // y los estados sin filas no rompen la respuesta.
        String cuerpo = mockMvc.perform(get("/api/v1/admin/metricas")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notificacionesPendientes").isNumber())
                .andExpect(jsonPath("$.notificacionesEnviadas").isNumber())
                .andExpect(jsonPath("$.notificacionesFallidas").isNumber())
                .andExpect(jsonPath("$.solicitudesNuevas").isNumber())
                .andExpect(jsonPath("$.solicitudesCerradas").isNumber())
                .andExpect(jsonPath("$.alertasActivas").isNumber())
                .andExpect(jsonPath("$.inmueblesTotales").isNumber())
                .andExpect(jsonPath("$.inmueblesEliminados").isNumber())
                .andExpect(jsonPath("$.usuariosTotales").isNumber())
                .andReturn().getResponse().getContentAsString();

        assertThat(campo(cuerpo, "inmueblesTotales"))
                .isGreaterThanOrEqualTo(campo(cuerpo, "inmueblesEliminados"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void insertarOutbox(long solicitudId, String estado) {
        jdbc.update("""
                INSERT INTO notificaciones_outbox
                    (solicitud_id, canal, destinatario_tipo, destino, asunto, cuerpo,
                     estado, intentos)
                VALUES (?, 'EMAIL', 'USUARIO', 'it-metricas@example.com',
                        'Métrica de prueba', 'Cuerpo de prueba', ?, 0)
                """, solicitudId, estado);
    }

    private long insertarInmueble() {
        return jdbc.queryForObject("""
                INSERT INTO inmuebles (titulo, precio, tipo, estado, direccion,
                                       municipio, provincia, lat, lng)
                VALUES (?, 150000, 'PISO', 'VENTA', 'Calle It 1',
                        'It-Municipio', 'It-Provincia', 40.4, -3.7)
                RETURNING id
                """, Long.class, PREFIJO_INMUEBLE + " " + UUID.randomUUID());
    }

    private void insertarAlerta(long usuarioId, String nombre, boolean activa) {
        jdbc.update("""
                INSERT INTO alertas_busqueda (usuario_id, nombre, activa)
                VALUES (?, ?, ?)
                """, usuarioId, nombre, activa);
    }

    /** Valor numérico de un campo del cuerpo (JsonPath devuelve Integer/Long). */
    private static long campo(String cuerpo, String nombre) {
        return ((Number) JsonPath.read(cuerpo, "$." + nombre)).longValue();
    }

    /** La verdad de un conteo, calculada por la BD con SQL independiente. */
    private long conteo(String sql) {
        Long total = jdbc.queryForObject(sql, Long.class);
        return total == null ? 0 : total;
    }

    private void registrarUsuario(String email, String rol) {
        jdbc.update("""
                INSERT INTO usuarios (email, password_hash, nombre, rol, activo)
                VALUES (?, ?, 'Usuario Test', ?, true)
                """, email, passwordEncoder.encode(PASSWORD), rol);
    }

    private String tokenAdmin() throws Exception {
        if (tokenAdmin == null) {
            String email = "it-admin-" + UUID.randomUUID() + "@example.com";
            registrarUsuario(email, "ADMIN");
            tokenAdmin = login(email);
        }
        return tokenAdmin;
    }

    private String login(String email) throws Exception {
        MvcResult resultado = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.accessToken");
    }
}
