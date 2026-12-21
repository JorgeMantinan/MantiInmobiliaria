package es.manti.profesionales.infra.adapter;

import es.manti.profesionales.domain.CanalNotificacion;
import es.manti.profesionales.domain.EstadoNotificacion;
import es.manti.profesionales.domain.NotificacionOutbox;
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
import java.util.Map;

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

    /** Envíos de la ventana agrupados por IP de origen (techo por origen, issue #143). */
    @Query("""
            SELECT f.origenIp, COUNT(f) FROM NotificacionOutbox f
            WHERE f.enviadoEn >= :desde AND f.origenIp IN :origenes
            GROUP BY f.origenIp
            """)
    Map<String, Long> enviadasPorOrigen(@Param("desde") Instant desde,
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
}
