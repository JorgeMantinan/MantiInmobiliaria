package es.manti.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Issue #56 — CORS con patrones de origen: el preview del frontend
 * ({@code https://mantiinmobiliaria-<hash>-manti.vercel.app}) casa con el
 * patrón de {@code ALLOWED_ORIGINS} y cualquier otro dominio sigue fuera de la
 * allowlist. Se valida el preflight ({@code OPTIONS}), que es lo que el
 * navegador emite antes de la petición real cross-origin; el filtro CORS
 * corta la cadena, así que el resto de filtros (rate limit, CSRF) no corre.
 */
@SpringBootTest(properties =
        "manti.cors.allowed-origins=https://mantiinmobiliaria.vercel.app,https://mantiinmobiliaria-*.vercel.app")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CorsPreviewsSeguridadTest {

    private static final String ORIGEN_PROD = "https://mantiinmobiliaria.vercel.app";
    private static final String ORIGEN_PREVIEW = "https://mantiinmobiliaria-abc123-manti.vercel.app";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void preflight_origenDeProduccion_siguePermitido() throws Exception {
        mockMvc.perform(preflight(ORIGEN_PROD))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ORIGEN_PROD))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test
    void preflight_origenPreviewDeVercel_casaConElPatron() throws Exception {
        mockMvc.perform(preflight(ORIGEN_PREVIEW))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ORIGEN_PREVIEW))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test
    void preflight_origenAjeno_noCasaYSeRechaza() throws Exception {
        mockMvc.perform(preflight("https://otro-dominio.ejemplo.com"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    private static MockHttpServletRequestBuilder preflight(String origen) {
        return options("/api/v1/inmuebles")
                .header("Origin", origen)
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", HttpHeaders.AUTHORIZATION);
    }
}
