package es.manti.shared.notificaciones;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Locale;

/**
 * Propiedades de las notificaciones (prefijo {@code manti.notificaciones}).
 * El interruptor global {@code enabled} decide si el despachador envía o sólo
 * encola: en local y en CI está a {@code false} para no spamear proveedores.
 *
 * <p>{@code topePorHora} (issue #44) es el tope GLOBAL de envíos por hora del
 * despachador (circuit breaker): sin él, el outbox amplifica —10
 * solicitudes/h por IP × N profesionales activos— y el proveedor corta el
 * canal. Sólo se cuentan envíos reales ({@code enviado_en} en la última
 * hora), así que el tope sobrevive a reinicios y vale para todas las
 * instancias.</p>
 *
 * <p>{@code topePorOrigen} (issue #143) es el techo de envíos por hora de
 * UNA IP origen: sin él, ~3 IPs con solicitudes legítimas pueden llenar el
 * cupo global y retrasar las notificaciones de los demás. Las filas SIN IP
 * (alertas de búsqueda y filas previas a V17) no se limitan por origen: sólo
 * por el tope global.</p>
 *
 * <p>Esta clase vive en {@code shared} (issue #57): es configuración de la
 * infraestructura de envío (Brevo/Telegram) compartida por todos los módulos,
 * no lógica de dominio de ninguno de ellos.</p>
 *
 * <p>Los secretos llegan SÓLO por variables de entorno (skill config-secrets):
 * nunca se escriben literales aquí.</p>
 */
@Slf4j
@ConfigurationProperties(prefix = "manti.notificaciones")
public record NotificacionesProperties(boolean enabled, Telegram telegram, Brevo brevo,
                                       int topePorHora, int topePorOrigen) {

    /** Tope global de envíos por hora (issue #44): un 0 apagaría el canal para siempre. */
    private static final int TOPE_MINIMO = 1;

    /** Falla al arrancar si un tope no es positivo (fail-fast, como AuthProperties). */
    @PostConstruct
    void validarConfiguracion() {
        if (topePorHora < TOPE_MINIMO) {
            throw new IllegalStateException(
                    "manti.notificaciones.tope-por-hora debe ser >= 1 (recibido: " + topePorHora
                            + "): un 0 cortaría el envío para siempre en vez de limitarlo");
        }
        if (topePorOrigen < TOPE_MINIMO) {
            throw new IllegalStateException(
                    "manti.notificaciones.tope-por-origen debe ser >= 1 (recibido: " + topePorOrigen
                            + "): un 0 cortaría para siempre todo lo que tenga IP de origen");
        }
        if (topePorOrigen > topePorHora) {
            // Combinación inútil (no ilegible): el tope global corta antes
            // que el techo por IP, así que éste nunca llega a morder.
            log.warn("manti.notificaciones.tope-por-origen ({}) es mayor que tope-por-hora ({}): "
                            + "el techo por IP nunca llegará a aplicarse porque el tope global "
                            + "corta antes — ¿typo en alguna de las dos variables?",
                    topePorOrigen, topePorHora);
        }
    }

    /** {@code TELEGRAM_BOT_TOKEN} + {@code TELEGRAM_CHAT_ID}. */
    public record Telegram(String botToken, String chatId) {

        public boolean tieneToken() {
            return botToken != null && !botToken.isBlank();
        }

        /** El chat_id del grupo es obligatorio para encolar avisos de Telegram. */
        public boolean tieneChat() {
            return chatId != null && !chatId.isBlank();
        }

        /** El bot token NUNCA aparece en logs (Bajo de la revisión del PR #64). */
        @Override
        public String toString() {
            return "Telegram[botToken=" + enmascarar(botToken) + ", chatId=" + chatId + "]";
        }
    }

    /** {@code BREVO_API_KEY} + remitente del email. */
    public record Brevo(String apiKey, String fromEmail, String fromName) {

        public boolean tieneCredencial() {
            return apiKey != null && !apiKey.isBlank();
        }

        /** La API key NUNCA aparece en logs (Bajo de la revisión del PR #64). */
        @Override
        public String toString() {
            return "Brevo[apiKey=" + enmascarar(apiKey)
                    + ", fromEmail=" + fromEmail + ", fromName=" + fromName + "]";
        }
    }

    /** Un secreto presente se sustituye por {@code ***}; el ausente se ve tal cual. */
    private static String enmascarar(String secreto) {
        return secreto == null || secreto.isBlank() ? String.valueOf(secreto) : "***";
    }
}
