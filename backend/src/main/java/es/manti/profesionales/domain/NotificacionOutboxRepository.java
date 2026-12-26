package es.manti.profesionales.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;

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
     *
     * <p><b>Techo por origen (issue #143)</b>: no se traen las filas cuya IP
     * ya alcanzó {@code topePorOrigen} envíos en la ventana —si lo hicieran,
     * su antigüedad las colocaría SIEMPRE al frente del lote FIFO y
     * bloquearían el paso de los demás—. Las filas SIN origen (alertas,
     * previas a V17) no se limitan: sólo les aplica el tope global.</p>
     *
     * @param canal          canal a despachar
     * @param lote           tamaño máximo del lote
     * @param desde          inicio de la ventana del tope (hace 1 hora)
     * @param topePorOrigen  envíos máximos por IP en la ventana (issue #143)
     */
    List<NotificacionOutbox> pendientes(CanalNotificacion canal, int lote, Instant desde,
                                        int topePorOrigen);

    /**
     * Envíos de la ventana AGRUPADOS por origen (issue #143): base con la que
     * el despachador aplica el techo por origen DENTRO de la pasada, en UNA
     * query (sin N+1 sobre el lote).
     *
     * <p>Al igual que {@link #enviadasDesde}, el conteo por origen es
     * BEST-EFFORT entre instancias: se lee antes del lote y sin transacción
     * atómica con los envíos, así que el exceso posible por pasada
     * simultánea es ≤ LOTE×N filas por IP (mismo criterio que el tope
     * global).</p>
     *
     * <p>El mapa es MULTI-FILA en origen (una entrada por IP con envíos en
     * la ventana): lo construye el adaptador a partir de su proyección
     * {@code List<OrigenConteo>} (issue #172).</p>
     *
     * @param desde   inicio de la ventana (hace 1 hora)
     * @param origenes IPs no nulas presentes en el lote
     * @return envíos por IP; una clave por cada IP que haya enviado en la ventana
     */
    Map<String, Long> enviadasPorOrigen(Instant desde, Collection<String> origenes);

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
     * <p><b>Multi-instancia (issue #143): el conteo es BEST-EFFORT.</b> Cada
     * instancia lee el total ANTES de coger su lote y luego envía sin
     * transacción atómica con el conteo, así que en pasadas simultáneas el
     * tope puede excederse en ≤ LOTE (20) filas POR INSTANCIA —el exceso
     * total, ≤ LOTE×N—. Se acepta a propósito: hacerlo atómico exigiría
     * bloquear filas o un UPDATE por envío para una contabilidad que la
     * ventana de 1 h absorbe sola. El {@code SKIP LOCKED} evita el solape
     * entre LECTURAS concurrentes; el envío sigue siendo at-least-once entre
     * la lectura y el marcado, así que la exclusividad real de las filas no
     * la da el lock — sólo la contabilidad es best-effort.</p>
     *
     * @param desde inicio de la ventana (hace 1 hora)
     * @return envíos en la ventana
     */
    long enviadasDesde(Instant desde);

    /**
     * Barrido de retención del outbox (la acción vive en
     * {@code NotificacionOutboxPurgaService}, en {@code application}).
     *
     * <p>Sólo borra filas <b>terminadas</b>: {@code ENVIADA} hace más de
     * {@code dias} desde su envío real ({@code enviado_en}, con
     * {@code COALESCE} sobre {@code creado_en}) y {@code FALLIDA} hace más de
     * {@code dias × 2} desde su creación. Las filas {@code PENDIENTE}
     * —reintentando o esperando cuota— <b>jamás</b> se tocan: aún representan
     * trabajo por entregar.</p>
     *
     * @param dias retención base en días (la de {@code FALLIDA} es el doble)
     * @return número de filas borradas
     */
    int purgarTerminadas(int dias);
}
