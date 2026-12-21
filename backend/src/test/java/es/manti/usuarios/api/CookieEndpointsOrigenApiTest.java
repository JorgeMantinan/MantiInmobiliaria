package es.manti.usuarios.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Review de seguridad PR #166 (ALTO): extremo a extremo contra los endpoints
 * con cookie de refresh. Con la allowlist del contexto (origen exacto de prod
 * + patrón anclado {@code https://mantiinmobiliaria-*-manti.vercel.app}):
 *
 * <ul>
 *   <li>preview legítimo → NO bloqueado (401: la petición de prueba no lleva
 *       cookie de refresh);</li>
 *   <li>origen reclamable por un tercero → 403 y NO se procesa nada (sin
 *       {@code Set-Cookie});</li>
 *   <li>sin cabecera {@code Origin} (curl/móvil) → no se valida nada.</li>
 * </ul>
 *
 * <p>El 403 lo levanta la cadena de seguridad con la MISMA allowlist que usa
 * el {@code CorsFilter} de Spring y, en última instancia,
 * {@code CookieEndpointOriginFilter} (defensa en profundidad): su mecanismo
 * unitario está en {@code CookieEndpointOriginFilterTest}. Las tres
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
    private static final String ORIGEN_PREVIEW = "https://mantiinmobiliaria-abc123-manti.vercel.app";
    private static final String ORIGEN_DE_TERCEROS = "https://mantiinmobiliaria-evil.vercel.app";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void refresh_conOrigenDePreviewLegitimo_noSeBloquea() throws Exception {
        mockMvc.perform(refresh().header(HttpHeaders.ORIGIN, ORIGEN_PREVIEW))
                .andExpect(status().isUnauthorized());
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
    void logout_conOrigenDeTerceros_devuelve403SinBorrarLaCookie() throws Exception {
        // Sin token el logout devolvería 204: el 403 demuestra que se corta
        // ANTES de que el servicio toque la sesión.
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
