package es.manti.profesionales.application;

import es.manti.profesionales.domain.SolicitudIdempotenciaRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Barrido de caducidad de las claves {@code Idempotency-Key} (issue #48).
 *
 * <p>La tabla {@code solicitudes_idempotencia} crece SIN LÍMITE (una fila por
 * cada alta con cabecera) y su replay sólo tiene sentido mientras el cliente
 * pueda reintentar; pasado ese margen la fila es puro peso muerto. La migración
 * V4 ya creó el índice {@code idx_solicitudes_idempotencia_creado_en}
 * <b>para este barrido</b>, de modo que el DELETE es un rango barato.</p>
 *
 * <p>La ejecución programada vive en {@link SolicitudIdempotenciaPurgaJob}
 * (cron diario); aquí sólo está la acción, para poder invocarla a mano y
 * probarla sin el planificador.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SolicitudIdempotenciaPurgaService {

    /**
     * Días que una clave gastada se conserva antes de borrarse. 30 días dan
     * margen holgado para cualquier reintento legítimo (los clientes reintentan
     * en segundos o minutos, nunca en semanas).
     */
    public static final int DIAS_RETENCION = 30;

    private final SolicitudIdempotenciaRepository idempotencia;

    /**
     * Borra las claves gastadas hace más de {@value #DIAS_RETENCION} días.
     *
     * @return número de filas borradas
     */
    @Transactional
    public int purgar() {
        int borradas = idempotencia.purgarAntiguas(DIAS_RETENCION);
        if (borradas > 0) {
            log.info("Purga de claves de idempotencia: {} fila(s) caducada(s) hace más de {} días borradas",
                    borradas, DIAS_RETENCION);
        }
        return borradas;
    }
}
