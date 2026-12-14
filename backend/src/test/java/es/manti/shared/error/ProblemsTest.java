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

    /**
     * Los caracteres no-ASCII <b>no</b> revientan {@code URI.create} (sólo lo
     * hacen los ilegales ASCII: {@code |}, espacios, {@code %} malformado), así
     * que esta ruta no entra en el fallback. Un {@code instance} de RFC 9457
     * sí que debe ser ASCII, así que sale percent-codificado en UTF-8.
     */
    @Test
    void crear_conRutaNoAscii_percentCodificaElInstance() {
        ProblemDetail pd = Problems.crear(HttpStatus.NOT_FOUND, "no-encontrado",
                "No encontrado", "La ruta solicitada no existe", request("/api/v1/rutañ"));

        assertThat(pd.getInstance()).hasToString("/api/v1/ruta%C3%B1");
    }

    // La rama `null` de `instanciaSegura` (el último recurso, si tampoco
    // UriComponentsBuilder puede construir el URI) queda SIN CUBRIR a
    // propósito: una vez que `URI.create` ha fallado por un carácter ilegal
    // ASCII (|, espacio, % malformado), `encode()` percent-codifica esos
    // octetos, así que `toUri()` siempre puede parsear el resultado. Cubrirla
    // exigiría un mock que rompa las DOS capas y sólo demostraría un imposible
    // teórico.

    private static HttpServletRequest request(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI(uri);
        return request;
    }
}
