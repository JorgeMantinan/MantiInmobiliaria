package es.manti.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Validación fail-fast de ALLOWED_ORIGINS: la allowlist CORS se comprueba al
 * arrancar (vacíos, {@code *} suelto, orígenes sin esquema y patrones
 * malformados rechazados) y se loguea la allowlist efectiva. Issue #56: los
 * patrones de origen de los previews de Vercel son válidos si están acotados.
 */
class CorsPropertiesValidacionTest {

    @Test
    void asterisco_fallaAlArrancar() {
        CorsProperties props = new CorsProperties(List.of("*"));
        assertThatThrownBy(props::origenesNormalizados)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'*'");
    }

    @Test
    void listaVacia_fallaAlArrancar() {
        assertThatThrownBy(() -> new CorsProperties(List.of()).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void origenVacio_fallaAlArrancar() {
        assertThatThrownBy(() -> new CorsProperties(List.of("  ")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("vacío");
    }

    @Test
    void origenSinEsquema_fallaAlArrancar() {
        assertThatThrownBy(() -> new CorsProperties(List.of("app.manti.es")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("esquema");
    }

    @Test
    void origenConEsquema_esValido() {
        CorsProperties props = new CorsProperties(List.of("https://app.manti.es"));
        assertThat(props.origenesNormalizados()).containsExactly("https://app.manti.es");
    }

    @Test
    void localhostSinEsquema_seNormalizaAHttp() {
        CorsProperties props = new CorsProperties(List.of(" localhost:3000 "));
        assertThat(props.origenesNormalizados()).containsExactly("http://localhost:3000");
    }

    @Test
    void localhostFalsoNoDominio_fallaAlArrancar() {
        assertThatThrownBy(() -> new CorsProperties(List.of("localhostevil.com")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void barraFinal_delHost_seElimina() {
        CorsProperties props = new CorsProperties(List.of("https://app.manti.es/"));
        assertThat(props.origenesNormalizados()).containsExactly("https://app.manti.es");
    }

    // --- Issue #56: patrones de origen (previews de Vercel) ---

    @Test
    void patronDePreviewDeVercel_esValido() {
        CorsProperties props =
                new CorsProperties(List.of("https://mantiinmobiliaria-*.vercel.app"));
        assertThat(props.origenesNormalizados())
                .containsExactly("https://mantiinmobiliaria-*.vercel.app");
    }

    @Test
    void patronDeSubdominio_esValido() {
        CorsProperties props = new CorsProperties(List.of("https://*.app.manti.es"));
        assertThat(props.origenesNormalizados()).containsExactly("https://*.app.manti.es");
    }

    @Test
    void origenExacto_yPatron_convivenEnLaAllowlist() {
        CorsProperties props = new CorsProperties(List.of(
                "https://mantiinmobiliaria.vercel.app",
                "https://mantiinmobiliaria-*.vercel.app",
                " http://localhost:3000 "));
        assertThat(props.origenesNormalizados()).containsExactly(
                "https://mantiinmobiliaria.vercel.app",
                "https://mantiinmobiliaria-*.vercel.app",
                "http://localhost:3000");
    }

    @Test
    void patronSinEsquemaHttps_fallaAlArrancar() {
        // http://* abriría cualquier origen inseguro; el esquema debe ser https.
        assertThatThrownBy(() -> new CorsProperties(List.of("http://*")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("https://");
    }

    @Test
    void patronSinDominio_fallaAlArrancar() {
        // 'https://*' no tiene dos etiquetas: no es un host con subdominio acotado.
        assertThatThrownBy(() -> new CorsProperties(List.of("https://*")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("etiquetas");
    }

    @Test
    void patronConComodinEnDominioRaiz_fallaAlArrancar() {
        // https://*.com casaría con cualquier web .com: el comodín sólo en
        // subdominios, las dos últimas etiquetas literales.
        assertThatThrownBy(() -> new CorsProperties(List.of("https://*.com")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("literales");
        assertThatThrownBy(() -> new CorsProperties(List.of("https://*.*")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CorsProperties(List.of("https://evil.*.com")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void patronConBasura_fallaAlArrancar() {
        assertThatThrownBy(() -> new CorsProperties(List.of("ftp://*.vercel.app")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("https://");
        assertThatThrownBy(() -> new CorsProperties(List.of("https://manti host-*.com")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class);
    }
}
