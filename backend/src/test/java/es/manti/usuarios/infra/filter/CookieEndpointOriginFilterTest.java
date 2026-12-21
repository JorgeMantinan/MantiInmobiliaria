package es.manti.usuarios.infra.filter;

import es.manti.config.CorsProperties;
import jakarta.servlet.FilterChain;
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
 * Review de seguridad PR #166 (ALTO, defensa en profundidad): el filtro de
 * ORIGEN de los endpoints con cookie exige que el header {@code Origin}, cuando
 * viene, case con la allowlist CORS validada (en la allowlist de prueba: origen
 * exacto de prod + patrón anclado al scope {@code -manti}).
 *
 * <p>Tests de unidad del filtro (sin contexto Spring): el 403 con ProblemDetail
 * y el paso de cadena se comprueban aquí; el comportamiento extremo a extremo
 * contra {@code /api/v1/auth/refresh} vive en
 * {@link es.manti.usuarios.api.CookieEndpointsOrigenApiTest}.</p>
 */
class CookieEndpointOriginFilterTest {

    private static final String REFRESH = "/api/v1/auth/refresh";
    private static final String ORIGEN_PREVIEW = "https://mantiinmobiliaria-abc123-manti.vercel.app";
    private static final String ORIGEN_DE_TERCEROS = "https://mantiinmobiliaria-evil.vercel.app";

    private final CookieEndpointOriginFilter filtro = new CookieEndpointOriginFilter(
            new CorsProperties(List.of(
                    "https://mantiinmobiliaria.vercel.app",
                    "https://mantiinmobiliaria-*-manti.vercel.app")));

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
    void refresh_conOrigenDePreviewLegitimo_pasaALaSiguienteCapa() throws Exception {
        Resultado resultado = filtrar(ORIGEN_PREVIEW, REFRESH);

        assertThat(resultado.cadena().getRequest()).isNotNull();
        assertThat(resultado.respuesta().getStatus()).isEqualTo(MockHttpServletResponse.SC_OK);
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
