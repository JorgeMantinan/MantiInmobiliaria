package es.manti.profesionales.infra.adapter;

import es.manti.shared.notificaciones.NotificacionesProperties;
import es.manti.shared.notificaciones.NotificacionException;
import es.manti.profesionales.domain.TelegramNotificadorPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Map;

/**
 * Adaptador del <b>Bot API de Telegram</b> para el envío de avisos.
 *
 * <p>El token viaja en la URI ({@code /bot<token>/sendMessage}): por eso los
 * mensajes de error se construyen aquí SIN replicar la URI ni el cuerpo de la
 * respuesta, y el despachador además retira el token de cualquier texto antes
 * de guardarlo en {@code ultimo_error} o de loguearlo.</p>
 *
 * <p>Clasificación de errores: 429 = flood temporal del Bot API →
 * reintentable CON espera ({@code retry_after} del cuerpo JSON, issue #143);
 * resto de 4xx = chat/token inválido → definitiva; 5xx/red → reintentable.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TelegramBotAdapter implements TelegramNotificadorPort {

    static final String URL_ENVIO = "https://api.telegram.org/bot{token}/sendMessage";

    /** Espera por defecto ante un 429 sin {@code retry_after} (issue #143). */
    static final Duration ESPERA_DEFECTO_CUOTA = Duration.ofSeconds(60);

    private final RestClient notificacionesRestClient;
    private final NotificacionesProperties propiedades;
    private final ObjectMapper objectMapper;

    @Override
    public void enviar(String chatId, String texto) {
        String token = token();
        if (chatId == null || chatId.isBlank()) {
            throw NotificacionException.definitiva("TELEGRAM_CHAT_ID sin configurar");
        }
        String cuerpo = objectMapper.writeValueAsString(Map.of("chat_id", chatId, "text", texto));
        try {
            notificacionesRestClient.post()
                    .uri(URL_ENVIO, token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(cuerpo)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            int estado = e.getStatusCode().value();
            if (estado == 429) {
                // Flood del Bot API (issue #143): es un estado TEMPORAL — un 429
                // marcaba la fila FALLIDA para siempre. Homólogo al ya corregido
                // en BrevoEmailAdapter: reintentable CON espera (retry_after).
                throw NotificacionException.reintentable(
                        "Telegram limitó el envío (HTTP 429)", esperaSugerida(e));
            }
            throw estado >= 400 && estado < 500
                    // chat_id inexistente o token inválido: reintentar no lo arregla
                    ? NotificacionException.definitiva("Telegram rechazó la petición (HTTP " + estado + ")")
                    : NotificacionException.reintentable("Telegram no disponible (HTTP " + estado + ")");
        } catch (RestClientException e) {
            throw NotificacionException.reintentable(
                    "Error de red con Telegram (" + e.getClass().getSimpleName() + ")");
        }
        log.debug("Aviso de Telegram enviado al chat {}", chatId);
    }

    /**
     * {@code retry_after} (segundos) que Telegram trae en el CUERPO JSON del
     * 429 ({@code {"parameters":{"retry_after":30}}} — no envía cabecera
     * {@code Retry-After}). Si el cuerpo no lo trae o no es JSON parseable,
     * se usa la espera por defecto.
     */
    private Duration esperaSugerida(RestClientResponseException e) {
        try {
            JsonNode raiz = objectMapper.readTree(e.getResponseBodyAsString());
            long segundos = raiz == null ? -1 : raiz.path("parameters").path("retry_after").asLong(-1);
            if (segundos > 0) {
                return Duration.ofSeconds(segundos);
            }
        } catch (RuntimeException cuerpoInesperado) {
            // Página de error u otro cuerpo no JSON: espera por defecto.
        }
        return ESPERA_DEFECTO_CUOTA;
    }

    /** @throws NotificacionException definitiva si falta el token */
    private String token() {
        NotificacionesProperties.Telegram telegram = propiedades.telegram();
        if (telegram == null || !telegram.tieneToken()) {
            throw NotificacionException.definitiva("TELEGRAM_BOT_TOKEN sin configurar");
        }
        return telegram.botToken();
    }
}
