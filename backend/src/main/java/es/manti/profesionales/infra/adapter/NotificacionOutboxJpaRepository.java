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
import java.util.List;

/** Repositorio JPA del outbox (implementación interna del puerto). */
public interface NotificacionOutboxJpaRepository extends JpaRepository<NotificacionOutbox, Long> {

    /**
     * Lote del despachador de UN canal, en el orden exacto de
     * {@code idx_outbox_pendiente (creado_en, id) WHERE estado='PENDIENTE'}:
     * el filtro por canal (issue #143) no rompe el orden, así que sigue
     * siendo Index Scan sin Sort.
     *
     * <p>Bloqueo {@code FOR UPDATE SKIP LOCKED} (multi-instancia): si otra
     * instancia ha cogido ya la fila, esta query no espera ni la devuelve.
     * JPQL no tiene cláusula {@code SKIP LOCKED}, así que se expresa con el
     * {@code @Lock} de JPA y el hint de timeout {@code -2} (= skip locked en
     * Hibernate).</p>
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            SELECT f FROM NotificacionOutbox f
            WHERE f.estado = :estado AND f.canal = :canal
            ORDER BY f.creadoEn ASC, f.id ASC
            """)
    List<NotificacionOutbox> pendientes(@Param("canal") CanalNotificacion canal,
                                        @Param("estado") EstadoNotificacion estado,
                                        Pageable pageable);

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
