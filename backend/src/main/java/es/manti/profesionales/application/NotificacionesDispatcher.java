package es.manti.profesionales.application;

import es.manti.shared.notificaciones.EmailNotificadorPort;
import es.manti.shared.notificaciones.NotificacionException;
import es.manti.shared.notificaciones.NotificacionesProperties;
import es.manti.profesionales.domain.NotificacionOutbox;
import es.manti.profesionales.domain.TelegramNotificadorPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Despachador del outbox: cada 15 s coge hasta 20 filas PENDIENTE y las envía
 * por su canal.
 *
 * <p><b>Las llamadas a Brevo/Telegram ocurren FUERA de cualquier
 * transacción</b> (skill rendimiento):</p>
 * <ol>
 *   <li>transacción de lectura corta que trae el lote;</li>
 *   <li>envío de cada fila sin transacción abierta;</li>
 *   <li>transacción propia por fila que la marca ENVIADA o FALLIDA.</li>
 * </ol>
 *
 * <p>Guard global {@code manti.notificaciones.enabled}: apagado (local y CI)
 * no lee ni envía nada, sólo log de debug. Apagado no significa que las filas
 * se pierdan: siguen en PENDIENTE y se enviarán al activarlo.</p>
 *
 * <p><b>Tope global por hora + cuota del proveedor (issue #44).</b> El outbox
 * amplifica (10 solicitudes/h por IP × N profesionales), así que el
 * despachador corta los envíos al llegar a
 * {@code manti.notificaciones.tope-por-hora} (circuit breaker contado con
 * los envíos reales de la última hora: sobrevive a reinicios y vale para
 * todas las instancias). Al cortar emite UNA alerta (log.error) y las filas
 * restantes quedan PENDIENTE — nunca se pierden ni consumen intentos. Si
 * además Brevo responde 429/402 (cuota suya), la fila se queda PENDIENTE sin
 * consumir intentos y la pasada entera se corta hasta la espera sugerida
 * (Retry-After si lo trae, 60 s por defecto), sin bloquear el hilo del
 * planificador.</p>
 *
 * <p>Al ser un envío <i>at-least-once</i>, si el proceso muere tras el envío y
 * antes del marcado, la fila se reenvía; los proveedores son idempotentes a
 * efectos prácticos (un email duplicado puntual es preferible a uno perdido).</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificacionesDispatcher {

    /** Tamaño del lote por pasada (ticket FASE 5). */
    static final int LOTE = 20;

    /** Tras 3 intentos fallidos la fila queda FALLIDA para siempre. */
    static final int MAXIMO_INTENTOS = 3;

    /** Ancho de la columna {@code ultimo_error} (varchar 500). */
    static final int LARGO_MAXIMO_ERROR = 500;

    /** Ventana del tope global de envíos (issue #44). */
    private static final Duration VENTANA_TOPE = Duration.ofHours(1);

    private final NotificacionOutboxService outbox;
    private final EmailNotificadorPort email;
    private final TelegramNotificadorPort telegram;
    private final NotificacionesProperties propiedades;

    /**
     * No enviar antes de este instante: la espera impuesta por la cuota de
     * Brevo (429/402 con Retry-After). En memoria a propósito (issue #44):
     * no bloquea el hilo del planificador y la siguiente pasada, a los 15 s,
     * la respeta. Es best-effort por instancia; el tope por hora sí es
     * global (está contado en BD).
     */
    private volatile Instant noEnviarAntesDe = Instant.EPOCH;

    /** Sólo se alerta UNA vez por disparo del tope (se rearma al bajar). */
    private boolean alertaTopeEmitida;

    @Scheduled(fixedDelay = 15000)
    public void despachar() {
        if (!propiedades.enabled()) {
            log.debug("Notificaciones deshabilitadas (manti.notificaciones.enabled=false): "
                    + "se omite el envío de las filas pendientes");
            return;
        }
        Instant ahora = Instant.now();
        if (ahora.isBefore(noEnviarAntesDe)) {
            log.debug("Despachador en espera de la cuota del proveedor hasta {}", noEnviarAntesDe);
            return;
        }
        int tope = propiedades.topePorHora();
        long enviadas = outbox.enviadasDesde(ahora.minus(VENTANA_TOPE));
        if (enviadas >= tope) {
            alertarTope(enviadas, tope);
            return;
        }
        alertaTopeEmitida = false;
        List<NotificacionOutbox> lote = outbox.pendientes(LOTE);
        if (lote.isEmpty()) {
            return;
        }
        log.debug("Despachando {} notificación(es) pendiente(s)", lote.size());
        for (NotificacionOutbox fila : lote) {
            if (enviadas >= tope) {
                // El tope se alcanzó EN medio de la pasada: el resto de filas
                // queda intacto (PENDIENTE, sin consumir intentos).
                alertarTope(enviadas, tope);
                return;
            }
            if (enviar(fila)) {
                enviadas++;
            }
            if (Instant.now().isBefore(noEnviarAntesDe)) {
                // Cuota del proveedor (429/402): corta la pasada entera; las
                // filas restantes se reintentarán tras la espera.
                return;
            }
        }
    }

    /**
     * Envía UNA fila y registra el resultado. Sin transacción activa.
     *
     * @return true si la fila quedó ENVIADA
     */
    private boolean enviar(NotificacionOutbox fila) {
        boolean enviado = false;
        boolean reintentable = true;
        Duration espera = null;
        String error = null;
        try {
            enviarPorCanal(fila);
            enviado = true;
        } catch (NotificacionException fallo) {
            error = limpiarError(fallo.getMessage());
            reintentable = fallo.esReintentable();
            espera = fallo.espera();
        } catch (RuntimeException inesperado) {
            // Caída de red, timeout u otro fallo no previsto: siempre se puede
            // reintentar (si persiste, a la 3ª la fila cae a FALLIDA).
            error = limpiarError(String.valueOf(inesperado));
        }

        if (enviado) {
            outbox.marcarEnviada(fila);
            log.debug("Notificación {} enviada por {}", fila.getId(), fila.getCanal());
            return true;
        }
        if (espera != null) {
            // Cuota agotada (issue #44): NO se quema el intento ni se marca
            // FALLIDA — la cuota vuelve y el envío debe poder reanudarse. La
            // fila queda PENDIENTE con el error y la pasada se corta.
            noEnviarAntesDe = Instant.now().plus(espera);
            outbox.marcarEspera(fila, error);
            log.error("ALERTA de cuota del proveedor: {} (fila {}). Despachador en espera "
                            + "hasta {}; las filas pendientes no consumen intentos",
                    error, fila.getId(), noEnviarAntesDe);
            return false;
        }
        int intentos = fila.getIntentos() + 1;
        boolean fallida = intentos >= MAXIMO_INTENTOS || !reintentable;
        outbox.marcarFalla(fila, error, fallida);
        log.warn("Notificación {} no enviada (intento {}/{}, canal {}): {}",
                fila.getId(), intentos, MAXIMO_INTENTOS, fila.getCanal(), error);
        return false;
    }

    /**
     * Alerta de cuota global (issue #44): UN log.error por disparo —si cada
     * pasada (15 s) lo repitiera, el alerta se perdería entre el ruido—. Las
     * filas cortadas quedan visibles en PENDIENTE con su {@code ultimo_error}.
     */
    private void alertarTope(long enviadas, int tope) {
        if (alertaTopeEmitida) {
            return;
        }
        alertaTopeEmitida = true;
        log.error("ALERTA de cuota: tope global de {} notificaciones/hora alcanzado ({} "
                        + "enviadas en la última hora); el resto queda PENDIENTE hasta que "
                        + "baje la ventana", tope, enviadas);
    }

    /**
     * Reinicia la espera de cuota impuesta por un 429/402. Sólo lo usan los
     * tests (no hay un caso de uso que lo llame en producción) para no tener
     * que esperar el Retry-After real en la suite.
     */
    public void reiniciarEsperaCuota() {
        noEnviarAntesDe = Instant.EPOCH;
    }

    private void enviarPorCanal(NotificacionOutbox fila) {
        if (fila.getCanal() == null) {
            throw NotificacionException.definitiva("canal de la fila " + fila.getId() + " ausente");
        }
        switch (fila.getCanal()) {
            case EMAIL -> email.enviar(fila.getDestino(), fila.getAsunto(), fila.getCuerpo());
            case TELEGRAM -> telegram.enviar(fila.getDestino(), fila.getCuerpo());
        }
    }

    /**
     * El error se guarda en {@code ultimo_error} (500) y se escribe en el log:
     * antes de hacerlo se retiran las credenciales por si un mensaje de error
     * las arrastrara (el token de Telegram viaja en la URI, la clave de Brevo
     * en una cabecera).
     */
    private String limpiarError(String mensaje) {
        String texto = mensaje == null || mensaje.isBlank() ? "error sin mensaje" : mensaje;
        texto = ocultar(texto, propiedades.telegram().botToken());
        texto = ocultar(texto, propiedades.brevo().apiKey());
        return texto.length() > LARGO_MAXIMO_ERROR
                ? texto.substring(0, LARGO_MAXIMO_ERROR)
                : texto;
    }

    private static String ocultar(String texto, String secreto) {
        return secreto == null || secreto.isBlank() ? texto : texto.replace(secreto, "***");
    }
}
