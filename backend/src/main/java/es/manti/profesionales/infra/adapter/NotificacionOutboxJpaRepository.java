package es.manti.profesionales.infra.adapter;

import es.manti.profesionales.domain.CanalNotificacion;
import es.manti.profesionales.domain.EstadoNotificacion;
import es.manti.profesionales.domain.NotificacionOutbox;
import es.manti.profesionales.domain.OrigenConteo;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/** Repositorio JPA del outbox (implementación interna del puerto). */
public interface NotificacionOutboxJpaRepository extends JpaRepository<NotificacionOutbox, Long> {

    /**
     * Lote del despachador de UN canal, en el orden exacto de
     * {@code idx_outbox_pendiente (creado_en, id) WHERE estado='PENDIENTE'}:
     * el filtro por canal (issue #143) no rompe el orden, así que sigue
     * siendo Index Scan sin Sort.
     *
     * <p><b>Techo por origen (issue #143)</b>: la subquery excluye las filas
     * cuya IP ya alcanzó el cupo en la ventana (así NO bloquean el lote FIFO
     * de los demás). Las filas sin IP (alertas, previas a V17) pasan sin
     * más. La tabla es pequeña y el conteo se apoya en
     * {@code idx_outbox_origen_envio}; el bloqueo {@code FOR UPDATE SKIP
     * LOCKED} sólo afecta a la query externa — la subquery sólo lee.</p>
     *
     * <p>JPQL no tiene cláusula {@code SKIP LOCKED}, así que se expresa con
     * el {@code @Lock} de JPA y el hint de timeout {@code -2} (= skip locked
     * en Hibernate).</p>
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            SELECT f FROM NotificacionOutbox f
            WHERE f.estado = :estado AND f.canal = :canal
              AND (f.origenIp IS NULL
                   OR (SELECT COUNT(e) FROM NotificacionOutbox e
                       WHERE e.origenIp = f.origenIp
                         AND e.enviadoEn >= :desde) < :topePorOrigen)
            ORDER BY f.creadoEn ASC, f.id ASC
            """)
    List<NotificacionOutbox> pendientes(@Param("canal") CanalNotificacion canal,
                                        @Param("estado") EstadoNotificacion estado,
                                        @Param("desde") Instant desde,
                                        @Param("topePorOrigen") int topePorOrigen,
                                        Pageable pageable);

    /**
     * Envíos de la ventana agrupados por IP de origen (techo por origen,
     * issue #143).
     *
     * <p><b>Multi-fila por diseño (issue #172)</b>: con 2+ IPs distintas en la
     * ventana la query devuelve 2+ filas y Spring Data sólo admite un
     * {@code Map} de retorno con EXACTAMENTE UNA fila
     * ({@code IncorrectResultSizeDataAccessException}). Se devuelve
     * {@code List<OrigenConteo>} y el adaptador traduce a {@code Map}.</p>
     */
    @Query("""
            SELECT new es.manti.profesionales.domain.OrigenConteo(f.origenIp, COUNT(f))
            FROM NotificacionOutbox f
            WHERE f.enviadoEn >= :desde AND f.origenIp IN :origenes
            GROUP BY f.origenIp
            """)
    List<OrigenConteo> enviadasPorOrigen(@Param("desde") Instant desde,
                                        @Param("origenes") Collection<String> origenes);

    /** UPDATE masivo (sin cargar la entidad): sólo la fila marcada. */
    @Modifying
    @Query("""
            UPDATE NotificacionOutbox f
            SET f.estado = :estado, f.intentos = :intentos, f.enviadoEn = :enviadoEn,
                f.ultimoError = null
            WHERE f.id = :id
            """)
    int marcarEnviada(@Param("id") Long id,
                      @Param("estado") EstadoNotificacion estado,
                      @Param("intentos") Short intentos,
                      @Param("enviadoEn") Instant enviadoEn);

    @Modifying
    @Query("""
            UPDATE NotificacionOutbox f
            SET f.estado = :estado, f.intentos = :intentos, f.ultimoError = :ultimoError
            WHERE f.id = :id
            """)
    int marcarFalla(@Param("id") Long id,
                    @Param("estado") EstadoNotificacion estado,
                    @Param("intentos") Short intentos,
                    @Param("ultimoError") String ultimoError);

    /**
     * Cuota del proveedor (issue #44): sólo el error — ni estado ni
     * intentos. La fila sigue PENDIENTE y se reintentará sin consumir
     * presupuesto de reintentos.
     */
    @Modifying
    @Query("""
            UPDATE NotificacionOutbox f
            SET f.ultimoError = :ultimoError
            WHERE f.id = :id
            """)
    int marcarEspera(@Param("id") Long id, @Param("ultimoError") String ultimoError);

    /**
     * Conteo para el tope global por hora (issue #44): envíos reales con
     * {@code enviado_en} en la ventana. Sin índice propio: la tabla es
     * pequeña y el conteo corre una vez por pasada (15 s).
     */
    @Query("SELECT COUNT(f) FROM NotificacionOutbox f WHERE f.enviadoEn >= :desde")
    long enviadasDesde(@Param("desde") Instant desde);

    /**
     * Conteo por estado para el panel del backoffice (UNA query, sin N+1):
     * filas {@code [estado, conteo]} — el {@code Map} directo NO vale, Spring
     * Data lo trata como resultado único y con varios estados la query ronda
     * el {@code singleResult}. Los estados sin filas no aparecen; el servicio
     * los lee en 0.
     */
    @Query("SELECT f.estado, COUNT(f) FROM NotificacionOutbox f GROUP BY f.estado")
    List<Object[]> contarPorEstado();

    /**
     * Barrido de retención del outbox: sólo filas TERMINADAS y antiguas.
     *
     * <p><b>ENVIADA se ancla en el ENVÍO REAL</b>, no en la creación:
     * {@code COALESCE(enviado_en, creado_en)}. Una fila creada hace 40 días
     * que sólo se envió hoy no puede salir en ESTA pasada — borrarla de
     * inmediato dejaría la ventana de 1 h ({@code enviado_en >= now()-1h},
     * que es lo que cuenta el tope global por hora) sin su fila y
     * <b>infracuentaría</b> el tope. La retención, por tanto, son 30 días
     * desde el envío real; el {@code COALESCE} sólo cubre la defensa de
     * filas anteriores a que {@code enviado_en} se rellenara siempre.
     * {@code FALLIDA} sigue por {@code creado_en}: nunca se envió, así que
     * no hay envío que anclar.</p>
     *
     * <p><b>FALLIDA conserva el doble</b> ({@code dias × 2}): su
     * {@code ultimo_error} es el único rastro diagnóstico y la tabla no
     * tiene columna de actualización que acote su frescura. Las
     * <b>PENDIENTE</b> no entran en el filtro: siguen en cola (o esperando
     * cuota, que también se guarda como PENDIENTE) y borrarlas perdería el
     * envío.</p>
     *
     * <p>Nativa para usar {@code now()} del servidor (el mismo reloj que
     * escriben {@code creado_en}/{@code enviado_en}) y para expresar
     * {@code make_interval}. El barrido se apoya en
     * {@code idx_outbox_terminal} (migración V18, parcial sobre las filas
     * terminales).</p>
     */
    @Modifying
    @Query(value = """
            DELETE FROM notificaciones_outbox
            WHERE (estado = 'ENVIADA'
                   AND COALESCE(enviado_en, creado_en) < now() - make_interval(days => :dias))
               OR (estado = 'FALLIDA'
                   AND creado_en < now() - make_interval(days => :dias * 2))
            """, nativeQuery = true)
    int purgarTerminadas(@Param("dias") int dias);
}
