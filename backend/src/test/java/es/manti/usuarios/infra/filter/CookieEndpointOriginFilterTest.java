package es.manti.usuarios.infra.filter;

import es.manti.config.CorsProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.util.ServletRequestPathUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Review de seguridad PR #166 (Fix A, ALTO): el filtro de ORIGEN de los
 * endpoints con cookie sólo admite orígenes EXACTOS de la allowlist —
 * ningún patrón, ni siquiera el anclado al scope {@code -manti}, porque el
 * dominio por defecto de Vercel ({@code <proyecto>.vercel.app}) es único por
 * proyecto y un atacante puede crear {@code mantiinmobiliaria-evil-manti}
 * (idéntico estructuralmente a un preview legítimo).
 *
 * <p>Tests de unidad del filtro (sin contexto Spring): el 403 con ProblemDetail
 * y el paso de cadena se comprueban aquí; el comportamiento extremo a extremo
 * contra {@code /api/v1/auth/refresh} vive en
 * {@link es.manti.usuarios.api.CookieEndpointsOrigenApiTest}.</p>
 */
class CookieEndpointOriginFilterTest {

    private static final String REFRESH = "/api/v1/auth/refresh";
    private static final String ORIGEN_PROD = "https://mantiinmobiliaria.vercel.app";
    private static final String ORIGEN_PREVIEW = "https://mantiinmobiliaria-abc123-manti.vercel.app";
    private static final String ORIGEN_DE_TERCEROS = "https://mantiinmobiliaria-evil.vercel.app";

    private final CookieEndpointOriginFilter filtro = new CookieEndpointOriginFilter(
            new CorsProperties(List.of(ORIGEN_PROD, "https://mantiinmobiliaria-*-manti.vercel.app")));

    @Test
    void refresh_conOrigenExactoDeProd_pasaALaSiguienteCapa() throws Exception {
        Resultado resultado = filtrar(ORIGEN_PROD, REFRESH);

        assertThat(resultado.cadena().getRequest()).isNotNull();
        assertThat(resultado.respuesta().getStatus()).isEqualTo(MockHttpServletResponse.SC_OK);
    }

    @Test
    void refresh_conOrigenDePreview_devuelve403PorSerSoloExacta() throws Exception {
        // Supera el CORS general (patrón anclado) pero NO el filtro de los
        // endpoints con cookie: Fix A del review PR #166.
        Resultado resultado = filtrar(ORIGEN_PREVIEW, REFRESH);

        assertThat(resultado.respuesta().getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
        assertThat(resultado.respuesta().getContentType()).contains("application/problem+json");
        assertThat(resultado.respuesta().getContentAsString())
                .contains("\"type\":\"https://api.manti.dev/problems/origen\"")
                .contains("\"status\":403");
        assertThat(resultado.cadena().getRequest()).isNull();
    }

    @Test
    void refresh_conOrigenDeTerceros_devuelve403SinInvocarLaCadena() throws Exception {
        Resultado resultado = filtrar(ORIGEN_DE_TERCEROS, REFRESH);

        assertThat(resultado.respuesta().getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
        assertThat(resultado.respuesta().getContentType()).contains("application/problem+json");
        assertThat(resultado.respuesta().getContentAsString())
                .contains("\"type\":\"https://api.manti.dev/problems/origen\"")
                .contains("\"status\":403");
        // La cadena NO se invocó: el endpoint no llegó a procesar nada.
        assertThat(resultado.cadena().getRequest()).isNull();
    }

    @Test
    void refresh_sinCabeceraOrigin_noSeValidaNada() throws Exception {
        Resultado resultado = filtrar(null, REFRESH);

        assertThat(resultado.cadena().getRequest()).isNotNull();
        assertThat(resultado.respuesta().getStatus()).isEqualTo(MockHttpServletResponse.SC_OK);
    }

    @Test
    void rutaDistinta_deLosEndpointsConCookie_noSeFiltra() throws Exception {
        // Sólo /refresh y /logout: en el resto el filtro ni se aplica, aunque
        // el origen fuera de un tercero.
        Resultado resultado = filtrar(ORIGEN_DE_TERCEROS, "/api/v1/auth/login");

        assertThat(resultado.cadena().getRequest()).isNotNull();
    }

    private record Resultado(MockHttpServletResponse respuesta, MockFilterChain cadena) {
    }

    private Resultado filtrar(String origen, String ruta) throws Exception {
        MockHttpServletRequest peticion = new MockHttpServletRequest("POST", ruta);
        if (origen != null) {
            peticion.addHeader(HttpHeaders.ORIGIN, origen);
        }
        ServletRequestPathUtils.parseAndCache(peticion);
        MockHttpServletResponse respuesta = new MockHttpServletResponse();
        MockFilterChain cadena = new MockFilterChain();
        filtro.doFilter(peticion, respuesta, cadena);
        return new Resultado(respuesta, cadena);
    }
}
