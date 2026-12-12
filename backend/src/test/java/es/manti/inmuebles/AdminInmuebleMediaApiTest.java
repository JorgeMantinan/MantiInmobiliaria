package es.manti.inmuebles;

import com.jayway.jsonpath.JsonPath;
import es.manti.inmuebles.domain.EstadoInmueble;
import es.manti.inmuebles.domain.Inmueble;
import es.manti.inmuebles.domain.InmuebleDatos;
import es.manti.inmuebles.domain.InmuebleRepository;
import es.manti.inmuebles.domain.TipoInmueble;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Backoffice de la galería multimedia (issue #18): alta por ruta (sólo
 * {@code /media/...}), PATCH parcial, DELETE y upload multipart, con 401
 * anónimo, 403 sin rol ADMIN, 400/404/409 de negocio y 201 + Location.
 *
 * <p>Los archivos subidos se escriben en {@code target/media-test} (directorio
 * de medios del perfil test, application-test.yml): NUNCA en
 * {@code frontend/public/media}, que es el directorio real del portal.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminInmuebleMediaApiTest {

    private static final long ID_INEXISTENTE = 987_654_321L;
    private static final String PASSWORD = "secreto123";
    private static final Path DIRECTORIO_TEST = Path.of("target", "media-test");
    /** Cabecera PNG mínima real (8 bytes de firma + padding). */
    private static final byte[] PNG_MINIMO = {
            (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0
    };

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private InmuebleRepository repository;

    private String tokenAdmin;

    @AfterEach
    void limpiarFixtures() throws IOException {
        jdbc.update("DELETE FROM inmuebles WHERE municipio LIKE 'It-%'");
        jdbc.update("DELETE FROM usuarios WHERE email LIKE 'it-%@example.com'");
        borrarRecursivo(DIRECTORIO_TEST);
    }

    // ------------------------------------------------------------------
    // Autorización
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "{0} {1} sin token -> 401")
    @CsvSource({
            "POST,   /api/v1/admin/inmuebles/1/media",
            "PATCH,  /api/v1/admin/inmuebles/1/media/1",
            "DELETE, /api/v1/admin/inmuebles/1/media/1",
            "POST,   /api/v1/admin/inmuebles/1/media/upload"
    })
    void escriturasSinToken_devuelven401(String metodo, String ruta) throws Exception {
        mockMvc.perform(request(HttpMethod.valueOf(metodo), java.net.URI.create(ruta))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"FOTO\",\"ruta\":\"/media/inmuebles/1/01.webp\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void crear_comoUsuarioNormal_devuelve403() throws Exception {
        mockMvc.perform(post(rutaMedia(1L))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + registrarUsuario())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoMedia("/media/inmuebles/1/01.webp", null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Acceso denegado"));
    }

    // ------------------------------------------------------------------
    // Alta por ruta
    // ------------------------------------------------------------------

    @Test
    void crear_comoAdmin_devuelve201ConLocationYSeVeEnElDetallePublico() throws Exception {
        long id = crearInmuebleComoAdmin();
        prepararArchivoEnDisco(id, "01.webp");

        String cuerpo = mockMvc.perform(post(rutaMedia(id))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoMedia("/media/inmuebles/" + id + "/01.webp", null)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        containsString("/api/v1/admin/inmuebles/"
                                + id + "/media/")))
                .andExpect(jsonPath("$.tipo").value("FOTO"))
                .andExpect(jsonPath("$.orden").value(1))
                .andExpect(jsonPath("$.id").isNumber())
                .andReturn().getResponse().getContentAsString();

        String ruta = JsonPath.read(cuerpo, "$.ruta");
        mockMvc.perform(get("/api/v1/inmuebles/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.media", hasSize(1)))
                .andExpect(jsonPath("$.media[0].ruta").value(ruta));
    }

    @Test
    void crear_conOrdenOpcional_despuesDeLaMaxima_loAsignaSolo() throws Exception {
        long id = crearInmuebleComoAdmin();
        insertarMedia(id, (short) 1);
        insertarMedia(id, (short) 2);
        prepararArchivoEnDisco(id, "03.webp");

        mockMvc.perform(post(rutaMedia(id))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoMedia("/media/inmuebles/" + id + "/03.webp", null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orden").value(3));
    }

    @Test
    void crear_conRutaQueNoEmpiezaPorMedia_devuelve400ConErrors() throws Exception {
        long id = crearInmuebleComoAdmin();

        mockMvc.perform(post(rutaMedia(id))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoMedia("https://ejemplo.com/foto.jpg", null)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validación fallida"))
                .andExpect(jsonPath("$.errors[0].field").value("ruta"));
    }

    @Test
    void crear_conRutaConTravesiaDeDirectorios_devuelve400() throws Exception {
        long id = crearInmuebleComoAdmin();

        mockMvc.perform(post(rutaMedia(id))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoMedia("/media/../application.yml", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("ruta"));
    }

    /** El alta por ruta no puede apuntar a un fichero que no está en disco. */
    @Test
    void crear_conRutaSinArchivoEnDisco_devuelve400ConErrors() throws Exception {
        long id = crearInmuebleComoAdmin();

        mockMvc.perform(post(rutaMedia(id))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoMedia("/media/inmuebles/" + id + "/no-existe.webp", null)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[0].field").value("ruta"));

        Integer filas = jdbc.queryForObject(
                "SELECT COUNT(*) FROM inmueble_media WHERE inmueble_id = ?", Integer.class, id);
        assertThat(filas).isZero();
    }

    @Test
    void crear_conOrdenDuplicado_devuelve409() throws Exception {
        long id = crearInmuebleComoAdmin();
        prepararArchivoEnDisco(id, "01.webp");
        prepararArchivoEnDisco(id, "02.webp");

        mockMvc.perform(post(rutaMedia(id))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoMedia("/media/inmuebles/" + id + "/01.webp", 1)))
                .andExpect(status().isCreated());

        // UNIQUE (inmueble_id, orden) de la migración V14 → 409 del advice.
        mockMvc.perform(post(rutaMedia(id))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoMedia("/media/inmuebles/" + id + "/02.webp", 1)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void crear_enInmuebleInexistente_devuelve404() throws Exception {
        mockMvc.perform(post(rutaMedia(ID_INEXISTENTE))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoMedia("/media/inmuebles/1/01.webp", null)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("No encontrado"));
    }

    // ------------------------------------------------------------------
    // PATCH parcial
    // ------------------------------------------------------------------

    @Test
    void actualizar_comoAdmin_devuelve200ConLosCambios() throws Exception {
        long id = crearInmuebleComoAdmin();
        long mediaId = insertarMedia(id, (short) 1);

        mockMvc.perform(patch(rutaMedia(id) + "/" + mediaId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"titulo\":\"Salón reformado\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value((int) mediaId))
                .andExpect(jsonPath("$.titulo").value("Salón reformado"))
                .andExpect(jsonPath("$.orden").value(1))
                .andExpect(jsonPath("$.ruta")
                        .value("/media/inmuebles/" + id + "/1.webp"));

        mockMvc.perform(patch(rutaMedia(id) + "/" + mediaId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orden\": 5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orden").value(5))
                // PATCH parcial: el título enviado antes no se resetea.
                .andExpect(jsonPath("$.titulo").value("Salón reformado"));
    }

    @Test
    void actualizar_mediaDeOtroInmueble_devuelve404() throws Exception {
        long primero = crearInmuebleComoAdmin();
        long segundo = crearInmuebleComoAdmin();
        long mediaAjena = insertarMedia(segundo, (short) 1);

        mockMvc.perform(patch(rutaMedia(primero) + "/" + mediaAjena)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"titulo\":\"No deberia poder\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("No encontrado"));
    }

    @Test
    void actualizar_inexistente_devuelve404() throws Exception {
        long id = crearInmuebleComoAdmin();

        mockMvc.perform(patch(rutaMedia(id) + "/" + ID_INEXISTENTE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orden\": 9}"))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------
    // DELETE
    // ------------------------------------------------------------------

    @Test
    void eliminar_comoAdmin_devuelve204YDesapareceDeLaGaleria() throws Exception {
        long id = crearInmuebleComoAdmin();
        long mediaId = insertarMedia(id, (short) 1);

        mockMvc.perform(delete(rutaMedia(id) + "/" + mediaId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/inmuebles/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.media").isArray())
                .andExpect(jsonPath("$.media", hasSize(0)));
    }

    @Test
    void eliminar_inexistente_devuelve404() throws Exception {
        long id = crearInmuebleComoAdmin();

        mockMvc.perform(delete(rutaMedia(id) + "/" + ID_INEXISTENTE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin()))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------
    // Upload multipart
    // ------------------------------------------------------------------

    @Test
    void subir_comoAdmin_devuelve201YElArchivoApareceEnElDirectorio() throws Exception {
        long id = crearInmuebleComoAdmin();
        MockMultipartFile archivo = new MockMultipartFile(
                "file", "foto-del-cliente.png", "image/png", PNG_MINIMO);

        String cuerpo = mockMvc.perform(multipart(rutaMedia(id) + "/upload")
                        .file(archivo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .param("titulo", "Fachada"))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        containsString("/api/v1/admin/inmuebles/"
                                + id + "/media/")))
                .andExpect(jsonPath("$.tipo").value("FOTO"))
                .andExpect(jsonPath("$.titulo").value("Fachada"))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.ruta").value(matchesPattern(
                        "/media/inmuebles/" + id + "/carga-[0-9]+-[0-9]+\\.png")))
                .andReturn().getResponse().getContentAsString();

        // El nombre NUNCA sale del cliente: sólo la extensión validada.
        String ruta = JsonPath.read(cuerpo, "$.ruta");
        assertThat(ruta).doesNotContain("foto-del-cliente");

        Path destino = DIRECTORIO_TEST.resolve("inmuebles")
                .resolve(String.valueOf(id)).resolve(ruta.substring(ruta.lastIndexOf('/') + 1));
        assertThat(Files.exists(destino)).isTrue();
        assertThat(Files.readAllBytes(destino)).isEqualTo(PNG_MINIMO);

        mockMvc.perform(get("/api/v1/inmuebles/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.media", hasSize(1)))
                .andExpect(jsonPath("$.media[0].ruta").value(ruta));
    }

    @Test
    void subir_conExtensionNoAdmitida_devuelve400ConErrors() throws Exception {
        long id = crearInmuebleComoAdmin();
        MockMultipartFile archivo = new MockMultipartFile(
                "file", "animacion.gif", "image/gif", PNG_MINIMO);

        mockMvc.perform(multipart(rutaMedia(id) + "/upload")
                        .file(archivo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[0].field").value("file"));

        // No se ha escrito nada en el directorio de medios.
        assertThat(Files.exists(DIRECTORIO_TEST.resolve("inmuebles")
                .resolve(String.valueOf(id)))).isFalse();
    }

    @Test
    void subir_archivoVacio_devuelve400() throws Exception {
        long id = crearInmuebleComoAdmin();
        MockMultipartFile vacio = new MockMultipartFile("file", "vacio.png", "image/png", new byte[0]);

        mockMvc.perform(multipart(rutaMedia(id) + "/upload")
                        .file(vacio)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("file"));
    }

    /** Multipart SIN la parte `file`: 400 con errors[].field=file (antes caía en el 500). */
    @Test
    void subir_sinParteFile_devuelve400ConErrors() throws Exception {
        long id = crearInmuebleComoAdmin();

        mockMvc.perform(multipart(rutaMedia(id) + "/upload")
                        .param("titulo", "Fachada")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Parámetro inválido"))
                .andExpect(jsonPath("$.errors[0].field").value("file"));
    }

    /**
     * {@code orden=-1} chocaría con el CHECK {@code ck_inmueble_media_orden} y
     * subiría como 409: con {@code @Min} en el parámetro se rechaza antes, como
     * 400 de validación, y no se escribe nada en disco.
     */
    @Test
    void subir_conOrdenNegativo_devuelve400SinEscribirNada() throws Exception {
        long id = crearInmuebleComoAdmin();

        mockMvc.perform(multipart(rutaMedia(id) + "/upload")
                        .file(new MockMultipartFile("file", "foto.png", "image/png", PNG_MINIMO))
                        .param("orden", "-1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validación fallida"));

        assertThat(Files.exists(DIRECTORIO_TEST.resolve("inmuebles").resolve(String.valueOf(id))))
                .isFalse();
    }

    /**
     * Si el INSERT posterior a escribir el archivo choca con la UNIQUE
     * {@code (inmueble_id, orden)}, el fichero se retira del directorio y sube
     * el 409: no queda ningún huérfano en disco (review PR #125).
     */
    @Test
    void subir_conOrdenDuplicado_borraElArchivoRecienEscrito() throws Exception {
        long id = crearInmuebleComoAdmin();
        insertarMedia(id, (short) 1);

        mockMvc.perform(multipart(rutaMedia(id) + "/upload")
                        .file(new MockMultipartFile("file", "foto.png", "image/png", PNG_MINIMO))
                        .param("orden", "1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://api.manti.dev/problems/conflicto-integridad"));

        Path carpeta = DIRECTORIO_TEST.resolve("inmuebles").resolve(String.valueOf(id));
        if (Files.exists(carpeta)) {
            try (var ficheros = Files.list(carpeta)) {
                assertThat(ficheros).isEmpty();
            }
        }
    }

    @Test
    void subir_conTituloDemasiadoLargo_devuelve400() throws Exception {
        long id = crearInmuebleComoAdmin();

        mockMvc.perform(multipart(rutaMedia(id) + "/upload")
                        .file(new MockMultipartFile("file", "foto.png", "image/png", PNG_MINIMO))
                        .param("titulo", "x".repeat(121))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validación fallida"));
    }

    @Test
    void subir_enInmuebleInexistente_devuelve404() throws Exception {
        MockMultipartFile archivo = new MockMultipartFile(
                "file", "foto.png", "image/png", PNG_MINIMO);

        mockMvc.perform(multipart(rutaMedia(ID_INEXISTENTE) + "/upload")
                        .file(archivo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("No encontrado"));
    }

    /**
     * Techo de 100 filas por galería (review PR #125): sin él un ADMIN podría
     * crear decenas de miles de filas y tumbar el detalle PÚBLICO con un GET.
     */
    @Test
    void crear_conLaGaleriaLlena_devuelve409() throws Exception {
        long id = crearInmuebleComoAdmin();
        llenarGaleria(id, 100);   // GestionMediaService.MAX_POR_INMUEBLE
        prepararArchivoEnDisco(id, "99.webp");

        mockMvc.perform(post(rutaMedia(id))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoMedia("/media/inmuebles/" + id + "/99.webp", 99)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type")
                        .value("https://api.manti.dev/problems/tope-media-alcanzado"))
                .andExpect(jsonPath("$.title").value("Límite de galería alcanzado"))
                .andExpect(jsonPath("$.detail").value(
                        org.hamcrest.Matchers.containsString("máximo 100")));
    }

    @Test
    void subir_conLaGaleriaLlena_devuelve409SinEscribirNada() throws Exception {
        long id = crearInmuebleComoAdmin();
        llenarGaleria(id, 100);   // GestionMediaService.MAX_POR_INMUEBLE

        mockMvc.perform(multipart(rutaMedia(id) + "/upload")
                        .file(new MockMultipartFile("file", "foto.png", "image/png", PNG_MINIMO))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdmin()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://api.manti.dev/problems/tope-media-alcanzado"));

        // El techo se comprueba ANTES de escribir en disco.
        assertThat(Files.exists(DIRECTORIO_TEST.resolve("inmuebles").resolve(String.valueOf(id))))
                .isFalse();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String rutaMedia(long inmuebleId) {
        return "/api/v1/admin/inmuebles/" + inmuebleId + "/media";
    }

    private static String cuerpoMedia(String ruta, Integer orden) {
        return """
                {"tipo":"FOTO","ruta":"%s"%s}
                """.formatted(ruta, orden == null ? "" : ",\"orden\": " + orden);
    }

    private long insertarMedia(long inmuebleId, short orden) {
        jdbc.update("""
                INSERT INTO inmueble_media (inmueble_id, tipo, ruta, orden)
                VALUES (?, 'FOTO', ?, ?)
                """, inmuebleId, "/media/inmuebles/" + inmuebleId + "/" + orden + ".webp", orden);
        return jdbc.queryForObject(
                "SELECT id FROM inmueble_media WHERE inmueble_id = ? AND orden = ?",
                Long.class, inmuebleId, orden);
    }

    /** Rellena la galería con {@code filas} sintéticas (orden 1..n) para probar el techo. */
    private void llenarGaleria(long inmuebleId, int filas) {
        jdbc.update("""
                INSERT INTO inmueble_media (inmueble_id, tipo, ruta, orden)
                SELECT ?, 'FOTO', ?, n
                FROM generate_series(1, """ + filas + ") AS n",
                inmuebleId, "/media/inmuebles/" + inmuebleId + "/relleno.webp");
    }

    /**
     * Escribe el fichero "de verdad" en el directorio de medios de test: el
     * alta por ruta sólo acepta ficheros que ya están en disco (review PR #125).
     */
    private void prepararArchivoEnDisco(long inmuebleId, String nombre) throws IOException {
        Path carpeta = DIRECTORIO_TEST.resolve("inmuebles").resolve(String.valueOf(inmuebleId));
        Files.createDirectories(carpeta);
        Files.write(carpeta.resolve(nombre), PNG_MINIMO);
    }

    private long crearInmuebleComoAdmin() throws Exception {
        String municipio = "It-" + UUID.randomUUID().toString().substring(0, 8);
        InmuebleDatos datos = new InmuebleDatos(
                "it-piso galeria", "Descripcion de prueba de la galeria", new BigDecimal("245000"),
                90, (short) 2, (short) 1, TipoInmueble.PISO, EstadoInmueble.VENTA,
                "Calle de prueba 1", "28001", municipio, "Madrid", 40.4, -3.7,
                "https://picsum.photos/seed/it/800/600", false);
        Inmueble creado = repository.guardar(Inmueble.nuevo(datos));
        return creado.getId();
    }

    /** Crea (una vez por clase) un usuario ADMIN con fixtures propios y hace login. */
    private String tokenAdmin() throws Exception {
        if (tokenAdmin == null) {
            String email = "it-admin-" + UUID.randomUUID() + "@example.com";
            jdbc.update("""
                    INSERT INTO usuarios (email, password_hash, nombre, rol, activo)
                    VALUES (?, ?, 'Admin Test', 'ADMIN', true)
                    """, email, passwordEncoder.encode(PASSWORD));
            tokenAdmin = JsonPath.read(login(email), "$.accessToken");
        }
        return tokenAdmin;
    }

    private String registrarUsuario() throws Exception {
        String email = "it-user-" + UUID.randomUUID() + "@example.com";
        return JsonPath.read(mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Usuario Test","email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    private String login(String email) throws Exception {
        MvcResult resultado = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        return resultado.getResponse().getContentAsString();
    }

    private static void borrarRecursivo(Path carpeta) throws IOException {
        if (!Files.exists(carpeta)) {
            return;
        }
        try (var walk = Files.walk(carpeta)) {
            for (Path hijo : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(hijo);
            }
        }
    }
}
