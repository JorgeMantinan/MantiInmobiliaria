package es.manti.profesionales.application;

import es.manti.shared.notificaciones.EmailNotificadorPort;
import es.manti.shared.notificaciones.NotificacionException;
import es.manti.shared.notificaciones.NotificacionesProperties;
import es.manti.profesionales.domain.CanalNotificacion;
import es.manti.profesionales.domain.NotificacionOutbox;
import es.manti.profesionales.domain.TelegramNotificadorPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Despachador del outbox: cada 15 s coge hasta 20 filas PENDIENTE POR CANAL y
 * las envía por su puerto.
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
 * consumir intentos y la espera sugerida (Retry-After si lo trae, 60 s por
 * defecto) se impone SIN bloquear el hilo del planificador.</p>
 *
 * <p><b>Gates de cuota POR CANAL + espera acotada (issue #143).</b> El
 * {@code noEnviarAntesDe} es por {@link CanalNotificacion}: un Retry-After
 * enorme de Brevo sólo silencia EMAIL y Telegram sigue despachando en la
 * misma pasada (y al revés). Toda espera impuesta se limita además a
 * {@link #ESPERA_MAXIMA} (60 min) para no dejar el canal mudo hasta el
 * reinicio.</p>
 *
 * <p><b>Conteo multi-instancia (issue #143): best-effort aceptado.</b> El
 * tope global se lee en BD ANTES del lote y cada instancia envía después
 * fuera de esa transacción, así que pasadas simultáneas de N instancias
 * pueden exceder el tope en ≤ {@link #LOTE} filas POR INSTANCIA. No se
 * bloquea nada por esta contabilidad: el {@code SKIP LOCKED} evita el solape
 * entre lecturas concurrentes (el envío sigue siendo at-least-once entre la
 * lectura y el marcado) y la ventana de 1 h absorbe el exceso. El techo
 * POR ORIGEN se cuenta con el mismo criterio ({@code enviadasPorOrigen}) y
 * también es best-effort entre instancias: mismo exceso ≤ LOTE×N, aquí por
 * IP. Detalle en {@code NotificacionOutboxRepository.enviadasDesde}.</p>
 *
 * <p>Al ser un envío <i>at-least-once</i>, si el proceso muere tras el envío y
 * antes del marcado, la fila se reenvía; los proveedores son idempotentes a
 * efectos prácticos (un email duplicado puntual es preferible a uno perdido).</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificacionesDispatcher {

    /** Tamaño del lote por pasada y canal (ticket FASE 5). */
    static final int LOTE = 20;

    /** Tras 3 intentos fallidos la fila queda FALLIDA para siempre. */
    static final int MAXIMO_INTENTOS = 3;

    /** Ancho de la columna {@code ultimo_error} (varchar 500). */
    static final int LARGO_MAXIMO_ERROR = 500;

    /** Ventana del tope global de envíos (issue #44). */
    private static final Duration VENTANA_TOPE = Duration.ofHours(1);

    /** Tope superior de la espera impuesta por un 429/402 (issue #143). */
    static final Duration ESPERA_MAXIMA = Duration.ofMinutes(60);

    private final NotificacionOutboxService outbox;
    private final EmailNotificadorPort email;
    private final TelegramNotificadorPort telegram;
    private final NotificacionesProperties propiedades;

    /**
     * No enviar por ESTE canal antes de este instante: la espera impuesta por
     * la cuota del proveedor (429/402 con Retry-After). En memoria a propósito
     * (issue #44): no bloquea el hilo del planificador y la siguiente pasada,
     * a los 15 s, la respeta. Es best-effort por instancia; el tope por hora
     * sí es global (está contado en BD).
     *
     * <p><b>Gate POR CANAL (issue #143)</b>: la espera de un canal jamás
     * silencia a los demás.</p>
     */
    private final EnumMap<CanalNotificacion, Instant> noEnviarAntesDe =
            new EnumMap<>(CanalNotificacion.class);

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
        Instant desde = ahora.minus(VENTANA_TOPE);
        int tope = propiedades.topePorHora();
        long enviadas = outbox.enviadasDesde(desde);
        if (enviadas >= tope) {
            alertarTope(enviadas, tope);
            return;
        }
        alertaTopeEmitida = false;
        // Un canal en espera de cuota SÓLO se salta a sí mismo (issue #143):
        // el resto de canales sigue despachando en la MISMA pasada.
        for (CanalNotificacion canal : CanalNotificacion.values()) {
            if (ahora.isBefore(esperaDe(canal))) {
                log.debug("Despachador en espera de la cuota de {} hasta {}",
                        canal, esperaDe(canal));
                continue;
            }
            enviadas = despacharCanal(canal, desde, enviadas, tope);
            if (enviadas >= tope) {
                alertarTope(enviadas, tope);
                return;
            }
        }
    }

    /**
     * Despacha el lote de UN canal: hasta {@link #LOTE} filas PENDIENTE. El
     * tope global se comprueba en cada fila; la espera de cuota corta SÓLO
     * este canal y el techo por origen SÓLO las filas de la IP que ya agotó
     * su cupo (issue #143) —el resto del lote sigue adelante—.
     *
     * @return envíos acumulados de la pasada (los de los canales ya
     *         despachados más los de este)
     */
    private long despacharCanal(CanalNotificacion canal, Instant desde, long enviadas, int tope) {
        int topePorOrigen = propiedades.topePorOrigen();
        List<NotificacionOutbox> lote = outbox.pendientes(canal, LOTE, desde, topePorOrigen);
        if (lote.isEmpty()) {
            return enviadas;
        }
        // Base de envíos por IP en la ventana: UNA query para todo el lote.
        Map<String, Long> enviadasPorOrigen = basePorOrigen(desde, lote);
        log.debug("Despachando {} notificación(es) pendiente(s) por {}", lote.size(), canal);
        for (NotificacionOutbox fila : lote) {
            if (enviadas >= tope) {
                // El tope se alcanzó EN medio de la pasada: el resto de filas
                // queda intacto (PENDIENTE, sin consumir intentos).
                return enviadas;
            }
            if (!cupoDeOrigenLibre(fila, enviadasPorOrigen, topePorOrigen)) {
                // La IP de la fila ya gastó SU cupo (issue #143): se salta sin
                // consumir intentos; la fila sigue PENDIENTE y volverá a
                // salir en las próximas pasadas (la query ya la excluye en
                // cuanto la ventana la sature del todo).
                log.debug("Fila {} retenida: tope por origen alcanzado en la ventana",
                        fila.getId());
                continue;
            }
            if (enviar(fila)) {
                enviadas++;
                if (fila.getOrigenIp() != null) {
                    enviadasPorOrigen.merge(fila.getOrigenIp(), 1L, Long::sum);
                }
            }
            if (Instant.now().isBefore(esperaDe(canal))) {
                // Cuota del proveedor (429/402): corta ESTE canal; el resto
                // de canales de la misma pasada sigue adelante (issue #143).
                break;
            }
        }
        return enviadas;
    }

    /** Envíos de la ventana por IP para las IPs del lote (sin IPs, sin query). */
    private Map<String, Long> basePorOrigen(Instant desde, List<NotificacionOutbox> lote) {
        List<String> origenes = lote.stream()
                .map(NotificacionOutbox::getOrigenIp)
                .filter(origen -> origen != null)
                .distinct()
                .toList();
        return origenes.isEmpty() ? Map.of() : outbox.enviadasPorOrigen(desde, origenes);
    }

    /**
     * ¿Le queda cupo a la IP de la fila en la ventana? Las filas SIN origen
     * (alertas issue #96 y previas a V17) sólo se limitan por el tope global.
     */
    private static boolean cupoDeOrigenLibre(NotificacionOutbox fila,
                                             Map<String, Long> enviadasPorOrigen,
                                             int topePorOrigen) {
        String origen = fila.getOrigenIp();
        return origen == null || enviadasPorOrigen.getOrDefault(origen, 0L) < topePorOrigen;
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
            // espera se impone SÓLO al canal de la fila y nunca supera
            // ESPERA_MAXIMA (issue #143), para no silenciarlo hasta el
            // reinicio.
            Duration limitada = limitarEspera(espera);
            imponerEspera(fila.getCanal(), limitada);
            outbox.marcarEspera(fila, error);
            log.error("ALERTA de cuota del canal {}: {} (fila {}). Despachador en espera "
                            + "hasta {}; las filas pendientes de este canal no consumen intentos",
                    fila.getCanal(), error, fila.getId(), esperaDe(fila.getCanal()));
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
     * Instante desde el que NO se envía por este canal (EPOCH = sin espera).
     */
    private synchronized Instant esperaDe(CanalNotificacion canal) {
        Instant hasta = noEnviarAntesDe.get(canal);
        return hasta == null ? Instant.EPOCH : hasta;
    }

    /** Impone la espera de cuota SÓLO a este canal (issue #143). */
    private synchronized void imponerEspera(CanalNotificacion canal, Duration espera) {
        noEnviarAntesDe.put(canal, Instant.now().plus(espera));
    }

    /**
     * Tope superior de la espera de cuota (issue #143): un Retry-After
     * enorme (p. ej. un día) no debe silenciar el canal hasta el reinicio.
     *
     * <p>Recortar a 60 min es un TRADE-OFF DELIBERADO del issue #143: se
     * prefiere un reintento temprano —que como mucho provoca otro 429, sin
     * quemar intentos— a dejar el canal mudo hasta el reinicio. No hay
     * backoff creciente a propósito.</p>
     */
    static Duration limitarEspera(Duration espera) {
        return espera.compareTo(ESPERA_MAXIMA) > 0 ? ESPERA_MAXIMA : espera;
    }

    /**
     * Reinicia la espera de cuota de TODOS los canales. Sólo lo usan los
     * tests (no hay un caso de uso que lo llame en producción) para no tener
     * que esperar el Retry-After real en la suite.
     */
    public synchronized void reiniciarEsperaCuota() {
        noEnviarAntesDe.clear();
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
