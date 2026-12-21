package es.manti.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Validación fail-fast de ALLOWED_ORIGINS: la allowlist CORS se comprueba al
 * arrancar (vacíos, {@code *} suelto, orígenes sin esquema, patrones
 * malformados y patrones reclamables por terceros rechazados) y se loguea la
 * allowlist efectiva. Issue #56: los patrones de origen de los previews de
 * Vercel son válidos si están acotados (ancla tras el comodín).
 */
class CorsPropertiesValidacionTest {

    private static final String PATRON_PREVIEW =
            "https://mantiinmobiliaria-*-manti.vercel.app";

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
    void origenExacto_seNormalizaAMinusculas() {
        // Host case-insensitive: la comparación con el header Origin (también
        // en minúsculas) debe ser estable, como con el equalsIgnoreCase que
        // tenía setAllowedOrigins (review PR #166, BAJO).
        CorsProperties props = new CorsProperties(List.of("https://App.Manti.es"));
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

    @Test
    void barraFinal_trasHostDeUnCaracter_seElimina() {
        // Off-by-one de sinBarraFinal (review PR #166, BAJO): con host de un
        // sólo carácter la barra final también se quita.
        CorsProperties props = new CorsProperties(List.of("https://a/"));
        assertThat(props.origenesNormalizados()).containsExactly("https://a");
    }

    // --- Issue #56: patrones de origen (previews de Vercel) ---

    @Test
    void patronDePreviewDeVercelAncladoAlScope_esValido() {
        CorsProperties props = new CorsProperties(List.of(PATRON_PREVIEW));
        assertThat(props.origenesNormalizados()).containsExactly(PATRON_PREVIEW);
    }

    @Test
    void patronDeSubdominio_esValido() {
        CorsProperties props = new CorsProperties(List.of("https://*.app.manti.es"));
        assertThat(props.origenesNormalizados()).containsExactly("https://*.app.manti.es");
    }

    @Test
    void patronEnDominioPropioSinAncla_esValido() {
        // Dominio propio (no está en la denylist de plataformas compartidas):
        // no hace falta ancla tras el comodín (review PR #166, MEDIO).
        CorsProperties props = new CorsProperties(List.of("https://app-*-interno.manti.es"));
        assertThat(props.origenesNormalizados()).containsExactly("https://app-*-interno.manti.es");
    }

    @Test
    void origenExacto_yPatron_convivenEnLaAllowlist() {
        CorsProperties props = new CorsProperties(List.of(
                "https://mantiinmobiliaria.vercel.app",
                PATRON_PREVIEW,
                " http://localhost:3000 "));
        assertThat(props.origenesNormalizados()).containsExactly(
                "https://mantiinmobiliaria.vercel.app",
                PATRON_PREVIEW,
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

    // --- Review de seguridad PR #166 (MEDIO): dominios de plataforma compartida ---

    @Test
    void patronSinAnclaEnDominioDePlataformaCompartida_fallaAlArrancar() {
        // Cualquiera con cuenta gratuita en Vercel/GitHub/Netlify reclama el
        // origen y, con allowCredentials=true, robaría la sesión (ALTO).
        assertThatThrownBy(() -> new CorsProperties(List.of("https://*.vercel.app")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("compartido");
        assertThatThrownBy(() -> new CorsProperties(List.of("https://*.github.io")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("compartido");
        assertThatThrownBy(() -> new CorsProperties(List.of("https://mantiinmobiliaria-*.vercel.app")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DESPUÉS del '*'");
    }

    @Test
    void patronSinAnclaEnDominioDePlataformaCompartidaNuevo_fallaAlArrancar() {
        // Denylist ampliada (review PR #166, BAJO): suffixes de más
        // plataformas gratuitas; workers.dev como representante.
        assertThatThrownBy(() -> new CorsProperties(List.of("https://*.workers.dev")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("compartido");
        assertThatThrownBy(() -> new CorsProperties(List.of("https://*.ngrok.app")).origenesNormalizados())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("compartido");
    }

    @Test
    void origenesExactos_excluyeLosPatronesYaNormalizados() {
        // Fix A del review PR #166: la allowlist estricta de los endpoints
        // con cookie sólo puede llevar orígenes sin comodín, en minúsculas.
        CorsProperties props = new CorsProperties(List.of(
                "https://App.Manti.es",
                PATRON_PREVIEW,
                " localhost:3000 "));
        assertThat(props.origenesExactos())
                .containsExactly("https://app.manti.es", "http://localhost:3000");
    }

    @Test
    void patronConAnclaEnDominioDePlataformaCompartida_esValido() {
        CorsProperties props = new CorsProperties(List.of(PATRON_PREVIEW));
        assertThat(props.origenesNormalizados()).containsExactly(PATRON_PREVIEW);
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
