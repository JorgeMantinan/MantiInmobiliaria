package es.manti.profesionales.application;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Purga programada del outbox de notificaciones (retención de PII del PR #152).
 *
 * <p><b>Diario a las 04:37 en {@code Europe/Madrid}</b> (fuera de hora punta y
 * desfasado de las otras dos purgas — 04:17 refresh tokens, 04:23 claves de
 * idempotencia— para que ningún DELETE se solape con otro; la zona se fija
 * para que la hora no dependa del TZ del host ni del contenedor) y sólo si
 * {@code manti.purgas.enabled=true} (default; el perfil de test lo apaga para
 * que ninguna tarea programada toque las filas de los tests). La acción en sí
 * vive en {@link NotificacionOutboxPurgaService}, que sí está siempre
 * disponible.</p>
 *
 * <p>Para que {@code @Scheduled} se dispare hace falta además el planificador
 * global ({@code es.manti.config.SchedulingConfig}, guard propio
 * {@code manti.scheduling.enabled}, apagado en el perfil de test): los dos
 * interruptores son independientes — planificador apagado ⇒ no se dispara
 * nada; aquí apagado ⇒ el planificador corre pero esta tarea no existe.</p>
 *
 * <p>Uso manual / diagnóstico: invocar {@link NotificacionOutboxPurgaService#purgar()}
 * desde un test o un endpoint interno; el DELETE es idempotente.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "manti.purgas", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class NotificacionOutboxPurgaJob {

    private final NotificacionOutboxPurgaService purgas;

    /** Cron: segundo 0, minuto 37, hora 4, todos los días → 04:37 (Madrid). */
    @Scheduled(cron = "0 37 4 * * *", zone = "Europe/Madrid")
    public void purgar() {
        log.debug("Purga programada del outbox de notificaciones");
        purgas.purgar();
    }
}
