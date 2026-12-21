package es.manti.shared.notificaciones;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * El {@code toString()} de las propiedades de notificaciones NUNCA debe
 * filtrar secretos (Bajo de la revisión del PR #64): si un registro de
 * arranque o un log de diagnóstico imprime el objeto, la API key de Brevo y
 * el bot token de Telegram aparecen como {@code ***}.
 */
class NotificacionesPropertiesTest {

    @Test
    void toString_enmascaraLaApiKeyDeBrevoYElBotTokenDeTelegram() {
        NotificacionesProperties propiedades = new NotificacionesProperties(
                true,
                new NotificacionesProperties.Telegram("tok-secreto-123", "-100456"),
                new NotificacionesProperties.Brevo("brv-secreto-xyz", "no-reply@manti.dev", "Manti"),
                500, 100);

        String texto = propiedades.toString();

        assertThat(texto)
                .as("ningún secreto debe aparecer en el toString")
                .doesNotContain("tok-secreto-123")
                .doesNotContain("brv-secreto-xyz")
                .contains("***")
                .contains("-100456")
                .contains("no-reply@manti.dev");
    }

    @Test
    void toString_conSecretosAusentes_noMarcaNada() {
        NotificacionesProperties propiedades = new NotificacionesProperties(
                false,
                new NotificacionesProperties.Telegram(null, null),
                new NotificacionesProperties.Brevo(null, null, null),
                500, 100);

        assertThat(propiedades.toString())
                .as("sin credenciales no hay nada que enmascarar")
                .doesNotContain("***");
    }

    // ------------------------------------------------------------------
    // Fail-fast de los topes (issues #44 y #143): un 0 por typo de
    // variable de entorno apagaría el envío para siempre en vez de limitarlo.
    // ------------------------------------------------------------------

    @Test
    void topePorHora_cero_fallaAlArrancar() {
        NotificacionesProperties propiedades = new NotificacionesProperties(
                false, null, null, 0, 100);

        assertThatThrownBy(propiedades::validarConfiguracion)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tope-por-hora");
    }

    @Test
    void topePorHora_positivo_esValido() {
        NotificacionesProperties propiedades = new NotificacionesProperties(
                false, null, null, 500, 100);

        assertThatCode(propiedades::validarConfiguracion).doesNotThrowAnyException();
    }

    @Test
    void topePorOrigen_cero_fallaAlArrancar() {
        NotificacionesProperties propiedades = new NotificacionesProperties(
                false, null, null, 500, 0);

        assertThatThrownBy(propiedades::validarConfiguracion)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tope-por-origen");
    }

    @Test
    void topePorOrigen_positivo_esValido() {
        NotificacionesProperties propiedades = new NotificacionesProperties(
                false, null, null, 500, 100);

        assertThatCode(propiedades::validarConfiguracion).doesNotThrowAnyException();
    }

    /** El techo por IP por encima del global SÓLO avisa (log.warn), no falla. */
    @Test
    void topePorOrigenMayorQueElGlobal_noFallaPeroEsInutil() {
        NotificacionesProperties propiedades = new NotificacionesProperties(
                false, null, null, 100, 500);

        assertThatCode(propiedades::validarConfiguracion)
                .as("combinación inútil pero legal: se loguea un warn, no se lanza")
                .doesNotThrowAnyException();
    }
}
