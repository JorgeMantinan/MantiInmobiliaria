package es.manti.shared.error;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Construcción del {@code instance} del ProblemDetail (issue #14): la ruta
 * cruda de la petición puede contener caracteres ilegales para
 * {@link java.net.URI#create} — {@code |}, que la firewall admite — y antes el
 * PROPIO manejador de errores reventaba ocultando el problema original.
 */
class ProblemsTest {

    @Test
    void crear_conRutaCanonica_usaLaRutaComoInstance() {
        ProblemDetail pd = Problems.crear(HttpStatus.NOT_FOUND, "no-encontrado",
                "No encontrado", "La ruta solicitada no existe", request("/api/v1/inmuebles/42"));

        assertThat(pd.getInstance()).hasToString("/api/v1/inmuebles/42");
        assertThat(pd.getType()).hasToString("https://api.manti.dev/problems/no-encontrado");
    }

    @Test
    void crear_conCaracterIlegalParaUri_noRompeElManejadorYDevuelveUnInstanceValido() {
        ProblemDetail pd = Problems.crear(HttpStatus.NOT_FOUND, "no-encontrado",
                "No encontrado", "La ruta solicitada no existe", request("/api/v1/ruta|ilegal"));

        assertThat(pd.getInstance()).isNotNull();
        assertThat(pd.getInstance().toString()).startsWith("/api/v1/ruta");
        // Sigue siendo un URI parseable (nada de `|` crudo)
        assertThat(pd.getInstance().toString()).doesNotContain("|");
        assertThat(pd.getStatus()).isEqualTo(404);
    }

    private static HttpServletRequest request(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI(uri);
        return request;
    }
}
