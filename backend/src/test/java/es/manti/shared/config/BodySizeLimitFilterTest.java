package es.manti.shared.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Límite de tamaño de cuerpo (pre-release): {@code Content-Length} declarado
 * por encima de 256 KiB → 413 ProblemDetail ({@code payload-too-large}) antes
 * de llegar al controlador. Sin la cabecera (chunked) la petición pasa.
 *
 * <p>Issue #18 / review del PR #125: la ruta de upload de la galería es la
 * ÚNICA exenta (tope propio de 512 MB) y el ÚNICO punto donde se admite
 * {@code multipart/*}: fuera de ella todo multipart se rechaza con 413 ANTES
 * de leer un byte, porque el parseo de {@code getParts()} no pasa por el
 * stream contado y un chunked sin {@code Content-Length} se bufferizaría
 * entero en el contenedor.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BodySizeLimitFilterTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void login_conContentLengthDe999999_devuelve413PayloadTooLarge() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.CONTENT_LENGTH, "999999")
                        .content("""
                                {"email":"ana@example.com","password":"clave-incorrecta-1"}
                                """))
                .andExpect(status().isContentTooLarge())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.type")
                        .value("https://api.manti.dev/problems/payload-too-large"));
    }

    @Test
    void solicitud_conContentLengthDe999999_devuelve413PayloadTooLarge() throws Exception {
        mockMvc.perform(post("/api/v1/solicitudes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.CONTENT_LENGTH, "999999")
                        .content("{}"))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.type")
                        .value("https://api.manti.dev/problems/payload-too-large"));
    }

    /** Chunked real (MockMvc no setea Content-Length): el stream contado da 413. */
    @Test
    void login_chunkedSinContentLength_conCuerpoGrande_devuelve413() throws Exception {
        byte[] cuerpoGrande = new byte[300_000]; // > 256 KiB, sin Content-Length

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoGrande))
                .andExpect(status().isContentTooLarge())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.type")
                        .value("https://api.manti.dev/problems/payload-too-large"));
    }

    /**
     * Multipart FUERA de la ruta de upload → 413 de raíz (review PR #125): el
     * parseo de {@code getParts()} no pasa por el stream contado, así que el
     * filtro rechaza todo {@code multipart/*} que no sea el endpoint de subida,
     * haya o no {@code Content-Length}.
     */
    @Test
    void multipartFueraDeUpload_conContentLengthGrande_devuelve413() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .header(HttpHeaders.CONTENT_LENGTH, "999999")
                        .content(new byte[1_000]))
                // Cortado por el filtro ANTES de llegar al controlador
                .andExpect(status().isContentTooLarge())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.type")
                        .value("https://api.manti.dev/problems/payload-too-large"))
                .andExpect(jsonPath("$.detail").value(BodySizeLimitFilter.MENSAJE_MULTIPART_NO_EXENTO));
    }

    /**
     * El caso DoS que motivó el cambio: multipart CHUNKED (sin
     * {@code Content-Length}) a una ruta permitAll. El contador del filtro no
     * mide el parseo de partes, así que sin esta regla el contenedor
     * bufferizaría el cuerpo entero (hasta el techo del multipart) antes de
     * que cualquier validación lo rechace.
     */
    @Test
    void multipartFueraDeUpload_sinContentLength_devuelve413() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .content(new byte[1_000]))   // MockMvc no setea Content-Length
                .andExpect(status().isContentTooLarge())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.type")
                        .value("https://api.manti.dev/problems/payload-too-large"))
                .andExpect(jsonPath("$.detail").value(BodySizeLimitFilter.MENSAJE_MULTIPART_NO_EXENTO));
    }

    /**
     * En la ruta exenta el multipart SÍ pasa (aquí sin token → 401 de la
     * cadena de seguridad, nunca 413), con y sin Content-Length.
     */
    @Test
    void upload_multipartSinContentLength_noEsCortadoPorElFiltro() throws Exception {
        mockMvc.perform(post("/api/v1/admin/inmuebles/1/media/upload")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .content(new byte[10]))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    /**
     * Variantes que "se parecen" a la ruta de upload: el filtro las ve con su
     * URI LITERAL (este test no pasa por MockMvc ni por el firewall, que en la
     * cadena real colapsa {@code //} y rechaza {@code ;}) y las rechaza con 413
     * sin dejar pasar la petición. Sólo el patrón exacto está exento.
     */
    @ParameterizedTest(name = "{0} -> 413")
    @ValueSource(strings = {
            "/api/v1/admin/inmuebles/1/media//upload",
            "/api/v1/admin/inmuebles/1/media/upload/",
            "/api/v1/admin/inmuebles/1/media/upload;jsessionid=x",
            "/api/v1/admin/inmuebles/abc/media/upload",
            "/api/v1/admin/inmuebles/1/media/upload/extra"
    })
    void filtro_rechazaCon413LasRutasCasiUpload(String ruta) throws Exception {
        BodySizeLimitFilter filtro = new BodySizeLimitFilter(512L * 1024 * 1024);
        MockHttpServletRequest peticion = new MockHttpServletRequest("POST", ruta);
        peticion.setContentType(MediaType.MULTIPART_FORM_DATA_VALUE);
        MockHttpServletResponse respuesta = new MockHttpServletResponse();
        MockFilterChain cadena = new MockFilterChain();

        filtro.doFilter(peticion, respuesta, cadena);

        assertThat(respuesta.getStatus()).isEqualTo(413);
        // Nunca llegó a la cadena: no se lee ni un byte del cuerpo.
        assertThat(cadena.getRequest()).isNull();
        assertThat(respuesta.getContentAsString()).contains("payload-too-large");
    }

    /** Control positivo: la ruta EXACTA sí pasa el filtro (y cae en auth → 401). */
    @Test
    void filtro_dejaPasarLaRutaExentaDeUpload() throws Exception {
        BodySizeLimitFilter filtro = new BodySizeLimitFilter(512L * 1024 * 1024);
        MockHttpServletRequest peticion = new MockHttpServletRequest("POST",
                "/api/v1/admin/inmuebles/1/media/upload");
        peticion.setContentType(MediaType.MULTIPART_FORM_DATA_VALUE);
        MockHttpServletResponse respuesta = new MockHttpServletResponse();
        MockFilterChain cadena = new MockFilterChain();

        filtro.doFilter(peticion, respuesta, cadena);

        assertThat(cadena.getRequest()).isNotNull();
        assertThat(respuesta.getStatus()).isEqualTo(200);   // sin respuesta propia: siguió la cadena
    }

    /** Ninguna de las variantes de la ruta de upload es exenta (regex exacta). */
    @Test
    void esSubidaMedia_soloAceptaElPatronExacto() {
        assertThat(BodySizeLimitFilter.esSubidaMedia("/api/v1/admin/inmuebles/1/media/upload")).isTrue();
        assertThat(BodySizeLimitFilter.esSubidaMedia("/api/v1/admin/inmuebles/1/media//upload")).isFalse();
        assertThat(BodySizeLimitFilter.esSubidaMedia("/api/v1/admin/inmuebles/1/media/upload/")).isFalse();
        assertThat(BodySizeLimitFilter.esSubidaMedia("/api/v1/admin/inmuebles/1/media/upload;jsessionid=x")).isFalse();
        assertThat(BodySizeLimitFilter.esSubidaMedia("/api/v1/admin/inmuebles/abc/media/upload")).isFalse();
        assertThat(BodySizeLimitFilter.esSubidaMedia("/api/v1/admin/inmuebles/1/media")).isFalse();
    }

    /**
     * La ÚNICA ruta exenta del techo de 256 KiB (issue #18): por encima de su
     * propio tope de 512 MB el filtro devuelve 413 con ESE límite en el detalle.
     */
    @Test
    void upload_conContentLengthDe600MB_devuelve413ConTopeDe512MB() throws Exception {
        mockMvc.perform(post("/api/v1/admin/inmuebles/1/media/upload")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .header(HttpHeaders.CONTENT_LENGTH, "600000000")
                        .content(new byte[10]))
                .andExpect(status().isContentTooLarge())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type")
                        .value("https://api.manti.dev/problems/payload-too-large"))
                .andExpect(jsonPath("$.detail").value(
                        "El cuerpo de la petición supera el máximo permitido (512 MB)"));
    }

    /**
     * Mismo endpoint por DEBAJO del tope: el filtro lo deja pasar y la petición
     * sigue su cadena (aquí sin token → 401 del recurso admin, nunca 413).
     */
    @Test
    void upload_conContentLengthDe400MB_noEsCortadoPorElFiltro() throws Exception {
        mockMvc.perform(post("/api/v1/admin/inmuebles/1/media/upload")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .header(HttpHeaders.CONTENT_LENGTH, "400000000")
                        .content(new byte[10]))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    /**
     * La exención es ESTRICTA del patrón: con un id no numérico la ruta NO es
     * la de upload y vuelve el límite genérico de 256 KiB.
     */
    @Test
    void upload_conIdNoNumerico_noEstaExento_devuelve413() throws Exception {
        mockMvc.perform(post("/api/v1/admin/inmuebles/abc/media/upload")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .header(HttpHeaders.CONTENT_LENGTH, "999999")
                        .content(new byte[10]))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.type")
                        .value("https://api.manti.dev/problems/payload-too-large"));
    }

    /** Sin Content-Length declarada (chunked) el filtro deja pasar la petición:
     *  el login llega al controlador y sólo falla por credenciales (401). */
    @Test
    void login_sinCabeceraContentLength_noDevuelve413() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"nadie@example.com","password":"clave-incorrecta-1"}
                                """))
                .andExpect(status().isUnauthorized());
    }
}
