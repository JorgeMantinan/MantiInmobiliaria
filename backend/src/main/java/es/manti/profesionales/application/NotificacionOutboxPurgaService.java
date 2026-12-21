package es.manti.profesionales.application;

import es.manti.profesionales.domain.NotificacionOutboxRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Purga de retención del outbox de notificaciones ({@code notificaciones_outbox}).
 *
 * <p>La tabla crece SIN LÍMITE (una fila por solicitud × gremio y una por
 * alerta de búsqueda) y sin ella nada nunca la encoge: el despachador sólo
 * LEE {@code PENDIENTE} y cuenta {@code ENVIADA} de la última hora, así que
 * las filas terminadas antiguas son peso muerto — y, desde el PR #152, <b>PII</b>:
 * cada fila guarda {@code origen_ip}, la IP del solicitante, que mientras vive
 * la fila vive también ella. Este barrido <b>cierra la retención de PII
 * pendiente del issue #143</b>: al borrar la fila desaparece su IP con ella
 * (no hay UPDATE que la anonimice a medias).</p>
 *
 * <p><b>Criterio</b> (estados del {@link es.manti.profesionales.domain.EstadoNotificacion}):
 * sólo se borra lo TERMINADO y viejo —</p>
 * <ul>
 *   <li>{@code ENVIADA} hace más de {@code manti.purgas.outbox-dias} (30);</li>
 *   <li>{@code FALLIDA} hace más de {@code manti.purgas.outbox-dias × 2} (60),
 *       porque su {@code ultimo_error} es el único rastro diagnóstico y no
 *       tiene columna de actualización que acote su frescura;</li>
 *   <li>{@code PENDIENTE} <b>jamás</b>: sigue en cola (una fila en espera de
 *       cuota también es PENDIENTE) y borrarla perdería el envío.</li>
 * </ul>
 *
 * <p>La retención es configurable con {@code manti.purgas.outbox-dias}
 * (default 30, ver {@code application.yml}); el interruptor global de las
 * purgas es el de siempre, {@code manti.purgas.enabled}, que decide si el job
 * llega a crearse.</p>
 *
 * <p>La ejecución programada vive en {@link NotificacionOutboxPurgaJob}
 * (cron diario); aquí sólo está la acción, para poder invocarla a mano y
 * probarla sin el planificador.</p>
 */
@Slf4j
@Service
public class NotificacionOutboxPurgaService {

    private final NotificacionOutboxRepository outbox;

    /** Retención base en días para las filas ENVIADA (FALLIDA usa el doble). */
    private final int diasRetencion;

    public NotificacionOutboxPurgaService(NotificacionOutboxRepository outbox,
                                          @Value("${manti.purgas.outbox-dias:30}") int diasRetencion) {
        if (diasRetencion < 1) {
            throw new IllegalArgumentException(
                    "manti.purgas.outbox-dias debe ser >= 1, fue " + diasRetencion);
        }
        this.outbox = outbox;
        this.diasRetencion = diasRetencion;
    }

    /**
     * Borra las filas terminadas fuera de retención (criterio en el javadoc de
     * la clase). Idempotente: una segunda pasada no encuentra nada.
     *
     * @return número de filas borradas (y con ellas su {@code origen_ip})
     */
    @Transactional
    public int purgar() {
        int borradas = outbox.purgarTerminadas(diasRetencion);
        if (borradas > 0) {
            log.info("Purga del outbox: {} fila(s) terminada(s) de más de {} días borradas "
                            + "(FALLIDA con el doble de retención)",
                    borradas, diasRetencion);
        }
        return borradas;
    }
}
