package es.manti.usuarios.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Review de seguridad PR #166 (Fix A, ALTO): extremo a extremo contra los
 * endpoints con cookie de refresh. La allowlist del contexto incluye el
 * origen exacto de prod Y el patrón de previews, pero
 * {@code /auth/refresh} y {@code /auth/logout} sólo admiten orígenes
 * EXACTOS:
 *
 * <ul>
 *   <li>origen exacto de prod → pasa (401: la petición de prueba no lleva
 *       cookie de refresh);</li>
 *   <li>origen de preview (patrón) → <b>403</b> con ProblemDetail: los
 *       previews no refrescan sesión (efecto intencionado, ver Fix A);</li>
 *   <li>origen reclamable por un tercero → 403 y NO se procesa nada (sin
 *       {@code Set-Cookie});</li>
 *   <li>sin cabecera {@code Origin} (curl/móvil) → no se valida nada.</li>
 * </ul>
 *
 * <p><b>Rationale del cambio de preview a 403</b>: el dominio por defecto de
 * Vercel ({@code <proyecto>.vercel.app}) es único por proyecto, así que un
 * atacante que cree {@code mantiinmobiliaria-evil-manti} obtiene un origen
 * estructuralmente idéntico a un preview legítimo y ningún patrón lo cierra.
 * Los previews se quedan con las lecturas públicas (GET de inmuebles,
 * mercado, gremios) y SIN sesión larga contra datos de producción hasta la
 * fase 2 de #56 (Neon branching + Deployment Protection). El mecanismo
 * unitario del filtro está en {@code CookieEndpointOriginFilterTest}. Las
 * peticiones llevan la cabecera CSRF {@code X-Requested-With} para que ningún
 * 403 venga del filtro de CSRF.</p>
 */
@SpringBootTest(properties =
        "manti.cors.allowed-origins=https://mantiinmobiliaria.vercel.app,https://mantiinmobiliaria-*-manti.vercel.app")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CookieEndpointsOrigenApiTest {

    private static final String REFRESH = "/api/v1/auth/refresh";
    private static final String LOGOUT = "/api/v1/auth/logout";
    private static final String CABECERA_CSRF = "X-Requested-With";
    private static final String ORIGEN_PROD = "https://mantiinmobiliaria.vercel.app";
    private static final String ORIGEN_PREVIEW = "https://mantiinmobiliaria-abc123-manti.vercel.app";
    private static final String ORIGEN_DE_TERCEROS = "https://mantiinmobiliaria-evil.vercel.app";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void refresh_conOrigenExactoDeProd_pasaAlEndpoint() throws Exception {
        mockMvc.perform(refresh().header(HttpHeaders.ORIGIN, ORIGEN_PROD))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refresh_conOrigenDePreview_devuelve403SoloSeAdmitenOrigenesExactos() throws Exception {
        // Supera el CORS general (patrón anclado) pero NO el filtro de los
        // endpoints con cookie: el 403 lo escribe CookieEndpointOriginFilter.
        mockMvc.perform(refresh().header(HttpHeaders.ORIGIN, ORIGEN_PREVIEW))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://api.manti.dev/problems/origen"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void refresh_conOrigenDeTerceros_devuelve403SinProcesar() throws Exception {
        mockMvc.perform(refresh().header(HttpHeaders.ORIGIN, ORIGEN_DE_TERCEROS))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void refresh_sinCabeceraOrigin_noSeValidaNada() throws Exception {
        mockMvc.perform(refresh())
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logout_conOrigenDePreview_devuelve403SinBorrarLaCookie() throws Exception {
        // Sin token el logout devolvería 204: el 403 demuestra que se corta
        // ANTES de que el servicio toque la sesión.
        mockMvc.perform(post(LOGOUT)
                        .header(CABECERA_CSRF, "XMLHttpRequest")
                        .header(HttpHeaders.ORIGIN, ORIGEN_PREVIEW))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void logout_conOrigenDeTerceros_devuelve403() throws Exception {
        mockMvc.perform(post(LOGOUT)
                        .header(CABECERA_CSRF, "XMLHttpRequest")
                        .header(HttpHeaders.ORIGIN, ORIGEN_DE_TERCEROS))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    private static MockHttpServletRequestBuilder refresh() {
        return post(REFRESH).header(CABECERA_CSRF, "XMLHttpRequest");
    }
}
