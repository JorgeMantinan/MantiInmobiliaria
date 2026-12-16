package es.manti.profesionales.domain;

import java.time.Instant;
import java.util.List;

/**
 * Puerto de persistencia del outbox de notificaciones.
 *
 * <p>Las escrituras de estado ({@link #marcarEnviada}, {@link #marcarFalla})
 * corren en la TRANSACCIÓN PROPIA que abre el servicio, nunca dentro de la
 * llamada HTTP al proveedor (skill rendimiento).</p>
 */
public interface NotificacionOutboxRepository {

    NotificacionOutbox guardar(NotificacionOutbox fila);

    /** Varios emails en UNA sola llamada (sin `save()` en bucle). */
    List<NotificacionOutbox> guardarTodas(List<NotificacionOutbox> filas);

    /**
     * Lote de filas PENDIENTE de UN canal, en el orden exacto del índice
     * parcial. El filtro por canal permite que un canal en espera de cuota no
     * ocupe el hueco de los demás (issue #143).
     */
    List<NotificacionOutbox> pendientes(CanalNotificacion canal, int lote);

    /** Éxito: estado ENVIADA, {@code enviado_en}, sin error y +1 intento. */
    void marcarEnviada(Long id, int intentos);

    /** Fracaso: +1 intento y error truncado; estado FALLIDA o PENDIENTE. */
    void marcarFalla(Long id, int intentos, String ultimoError, boolean fallida);

    /**
     * Cuota del proveedor (429/402, issue #44): guarda el error SIN consumir
     * intentos y sin tocar el estado (la fila sigue PENDIENTE). El
     * despachador corta la pasada y reintentará cuando pase la espera.
     *
     * @param id          identificador de la fila
     * @param ultimoError mensaje ya truncado a 500 caracteres
     */
    void marcarEspera(Long id, String ultimoError);

    /**
     * Nº de envíos reales desde un instante (para el tope global por hora,
     * issue #44): cuenta las filas ENVIADAS con {@code enviado_en} en la
     * ventana — sobrevive a reinicios y vale para todas las instancias.
     *
     * @param desde inicio de la ventana (hace 1 hora)
     * @return envíos en la ventana
     */
    long enviadasDesde(Instant desde);
}
