package es.manti.shared.notificaciones;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Adaptador de email vía <b>Brevo</b> (API SMTP v3).
 *
 * <p>Anti-corruption layer: los consumidores sólo conocen
 * {@link EmailNotificadorPort}; el payload, la cabecera {@code api-key} y las
 * casuísticas de error viven aquí. La clave NUNCA se escribe en un log ni en
 * {@code ultimo_error}.</p>
 *
 * <p>Códigos de error: faltan credencial o el proveedor rechaza la petición
 * (4xx) → fallo <b>definitivo</b> (reintentar no lo arregla); 5xx o red →
 * fallo <b>reintentable</b> hasta 3 intentos. Excepción de cuota (issue #44):
 * <b>429 y 402</b> son reintentables CON ESPERA — traen la cabecera
 * {@code Retry-After} si Brevo la envía (sólo se admite el formato de
 * segundos; el HTTP-date cae al default de 60 s)—, porque la cuota agotada
 * es un estado temporal: clasificarla como definitiva dejaba el canal muerto
 * para siempre.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BrevoEmailAdapter implements EmailNotificadorPort {

    static final String URL_ENVIO = "https://api.brevo.com/v3/smtp/email";

    /** Espera por defecto ante un 429/402 sin cabecera Retry-After (issue #44). */
    static final Duration ESPERA_DEFECTO_CUOTA = Duration.ofSeconds(60);

    private final RestClient notificacionesRestClient;
    private final NotificacionesProperties propiedades;
    private final ObjectMapper objectMapper;

    @Override
    public void enviar(String destino, String asunto, String html) {
        NotificacionesProperties.Brevo brevo = propiedades.brevo();
        if (brevo == null || !brevo.tieneCredencial()) {
            throw NotificacionException.definitiva("BREVO_API_KEY sin configurar");
        }
        String cuerpo = objectMapper.writeValueAsString(payload(destino, asunto, html, brevo));
        try {
            notificacionesRestClient.post()
                    .uri(URL_ENVIO)
                    .header("api-key", brevo.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(cuerpo)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw clasificar(e);
        }
        // El destino es PII: se loguea enmascarado (follow-up #98), igual que
        // el resto de avisos de email del backend.
        log.debug("Email enviado a {}", Emails.mascarar(destino));
    }

    private static Map<String, Object> payload(String destino, String asunto, String html,
                                               NotificacionesProperties.Brevo brevo) {
        Map<String, Object> remitente = new LinkedHashMap<>();
        remitente.put("email", brevo.fromEmail());
        remitente.put("name", brevo.fromName());
        Map<String, Object> destinatario = new LinkedHashMap<>();
        destinatario.put("email", destino);
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("sender", remitente);
        cuerpo.put("to", List.of(destinatario));
        cuerpo.put("subject", asunto);
        cuerpo.put("htmlContent", html);
        return cuerpo;
    }

    /**
     * 429/402 = cuota agotada o crédito insuficiente (reintentable CON
     * espera, issue #44); el resto de 4xx = petición malformada o credencial
     * rechazada (no se reintenta).
     */
    private static NotificacionException clasificar(RestClientException e) {
        int estado = e instanceof RestClientResponseException r
                ? r.getStatusCode().value()
                : 0;
        if (estado == 429 || estado == 402) {
            String motivo = estado == 429
                    ? "Brevo limitó el envío por cuota (HTTP 429)"
                    : "Brevo rechazó el envío por crédito insuficiente (HTTP 402)";
            return NotificacionException.reintentable(motivo, esperaSugerida(e));
        }
        if (estado >= 400 && estado < 500) {
            return NotificacionException.definitiva("Brevo rechazó la petición (HTTP " + estado + ")");
        }
        if (estado > 0) {
            return NotificacionException.reintentable("Brevo no disponible (HTTP " + estado + ")");
        }
        return NotificacionException.reintentable(
                "Error de red con Brevo (" + e.getClass().getSimpleName() + ")");
    }

    /**
     * {@code Retry-After} en segundos si Brevo lo trae (el formato HTTP-date
     * no se interpreta: se usa el default); mínimo 1 s.
     */
    private static Duration esperaSugerida(RestClientException e) {
        if (e instanceof RestClientResponseException r) {
            String cabecera = r.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER);
            if (cabecera != null) {
                try {
                    return Duration.ofSeconds(Math.max(1, Long.parseLong(cabecera.trim())));
                } catch (NumberFormatException formatoNoSoportado) {
                    // HTTP-date u otro formato: se cae a la espera por defecto.
                }
            }
        }
        return ESPERA_DEFECTO_CUOTA;
    }
}
