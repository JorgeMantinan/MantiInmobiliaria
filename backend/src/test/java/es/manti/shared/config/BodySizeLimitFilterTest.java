package es.manti.shared.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Límite de tamaño de cuerpo (pre-release): {@code Content-Length} declarado
 * por encima de 256 KiB → 413 ProblemDetail ({@code payload-too-large}) antes
 * de llegar al controlador. Sin la cabecera (chunked) la petición pasa.
 *
 * <p>Issue #18: la ruta de upload de la galería es la ÚNICA exenta, con su
 * propio tope de 512 MB; el resto (multipart incluido) sigue cortado a 256 KiB.</p>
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
     * SIN la exención genérica de multipart (issue #18): fuera de la ruta de
     * upload, un multipart con {@code Content-Length} gigante también se corta
     * a 256 KiB. Antes de este cambio todo multipart pasaba sin medir.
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
                        .value("https://api.manti.dev/problems/payload-too-large"));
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
