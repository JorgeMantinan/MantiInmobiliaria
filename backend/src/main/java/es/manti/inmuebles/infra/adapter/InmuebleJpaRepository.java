package es.manti.inmuebles.infra.adapter;

import es.manti.inmuebles.domain.EstadoInmueble;
import es.manti.inmuebles.domain.Inmueble;
import es.manti.inmuebles.domain.InmuebleAdminResumen;
import es.manti.inmuebles.domain.InmuebleResumen;
import es.manti.inmuebles.domain.TipoInmueble;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Repositorio JPA de {@code inmuebles}. OCHO queries de listado — cuatro órdenes
 * × (sin cursor | con cursor) — por dos motivos medidos con EXPLAIN ANALYZE:
 *
 * <ol>
 *   <li><b>Sin cursor</b> la query no lleva predicado de keyset: la B-tree
 *       ({@code idx_inmuebles_creado_en_id} / {@code idx_inmuebles_precio_id})
 *       entrega las filas ya ordenadas y el {@code LIMIT} corta en la primera
 *       página (Index Scan Backward, sin Sort).</li>
 *   <li><b>Con cursor</b> el predicado va como <i>rango sobre la columna de
 *       orden</i> ({@code created_at <= ?} + desempate) y NO como
 *       {@code (? IS NULL OR a < ? OR ...)}: con la guarda {@code IS NULL}
 *       PostgreSQL no puede convertir la expresión en <i>Index Cond</i> y cae
 *       en un Filter que recorre el índice entero — medido: 0,08 ms vs 38 ms
 *       con 200 000 filas. Por eso el "sin cursor" es un método aparte.</li>
 * </ol>
 *
 * El predicado es keyset, nunca OFFSET (skill consultas-eficientes); el
 * {@code Pageable} sólo aporta el {@code LIMIT}.
 */
public interface InmuebleJpaRepository extends JpaRepository<Inmueble, Long> {

    /**
     * Filtros comunes; los nulos se eliminan (cada parámetro sólo aparece en su
     * rama). El patrón de municipio NO se envuelve en {@code LOWER()}: Hibernate
     * no infiere el tipo JDBC de un parámetro dentro de una función y lo bindea
     * como {@code JAVA_OBJECT} (null → bytea en pgjdbc →
     * {@code function lower(bytea) does not exist} al listar sin filtros). El
     * plegado de mayúsculas del patrón se hace en Java
     * ({@link PatronMunicipio#de}, en infra); la columna sí lleva
     * {@code LOWER()} para seguir usando el índice GIN trgm sobre
     * {@code lower(municipio)}.
     */
    String FILTROS = """
            AND (:estado IS NULL OR i.estado = :estado)
            AND (:tipo IS NULL OR i.tipo = :tipo)
            AND (:municipioPatron IS NULL OR LOWER(i.municipio) LIKE :municipioPatron ESCAPE '!')
            AND (:precioMin IS NULL OR i.precio >= :precioMin)
            AND (:precioMax IS NULL OR i.precio <= :precioMax)
            AND (:habitacionesMin IS NULL OR i.habitaciones >= :habitacionesMin)
            AND (:destacado IS NULL OR i.destacado = :destacado)
            """;

    String RESUMEN = """
            SELECT new es.manti.inmuebles.domain.InmuebleResumen(
                i.id, i.titulo, i.precio, i.tipo, i.estado, i.superficieM2,
                i.habitaciones, i.banios, i.municipio, i.provincia, i.imagenUrl,
                i.destacado, i.lat, i.lng, i.createdAt)
            FROM Inmueble i
            WHERE i.eliminadoEn IS NULL
            """;

    // ------------------------------------------------------------------
    // Orden por defecto: created_at DESC, id DESC
    // ------------------------------------------------------------------

    @Query(RESUMEN + FILTROS + """
            ORDER BY i.createdAt DESC, i.id DESC
            """)
    List<InmuebleResumen> listarPorCreadoDesc(
            @Param("estado") EstadoInmueble estado,
            @Param("tipo") TipoInmueble tipo,
            @Param("municipioPatron") String municipioPatron,
            @Param("precioMin") BigDecimal precioMin,
            @Param("precioMax") BigDecimal precioMax,
            @Param("habitacionesMin") Short habitacionesMin,
            @Param("destacado") Boolean destacado,
            Pageable pageable);

    /** Keyset: {@code (created_at, id) < (?, ?)} expresado como rango + desempate. */
    @Query(RESUMEN + FILTROS + """
            AND i.createdAt <= :cursorCreadoEn
            AND (i.createdAt < :cursorCreadoEn OR i.id < :cursorId)
            ORDER BY i.createdAt DESC, i.id DESC
            """)
    List<InmuebleResumen> listarPorCreadoDescConCursor(
            @Param("estado") EstadoInmueble estado,
            @Param("tipo") TipoInmueble tipo,
            @Param("municipioPatron") String municipioPatron,
            @Param("precioMin") BigDecimal precioMin,
            @Param("precioMax") BigDecimal precioMax,
            @Param("habitacionesMin") Short habitacionesMin,
            @Param("destacado") Boolean destacado,
            @Param("cursorCreadoEn") Instant cursorCreadoEn,
            @Param("cursorId") Long cursorId,
            Pageable pageable);

    // ------------------------------------------------------------------
    // sort=createdAt,asc (issue #19 — sort en formato campo,direccion)
    // ------------------------------------------------------------------

    @Query(RESUMEN + FILTROS + """
            ORDER BY i.createdAt ASC, i.id ASC
            """)
    List<InmuebleResumen> listarPorCreadoAsc(
            @Param("estado") EstadoInmueble estado,
            @Param("tipo") TipoInmueble tipo,
            @Param("municipioPatron") String municipioPatron,
            @Param("precioMin") BigDecimal precioMin,
            @Param("precioMax") BigDecimal precioMax,
            @Param("habitacionesMin") Short habitacionesMin,
            @Param("destacado") Boolean destacado,
            Pageable pageable);

    /** Keyset: {@code (created_at, id) >= (?, ?)} expresado como rango + desempate. */
    @Query(RESUMEN + FILTROS + """
            AND i.createdAt >= :cursorCreadoEn
            AND (i.createdAt > :cursorCreadoEn OR i.id > :cursorId)
            ORDER BY i.createdAt ASC, i.id ASC
            """)
    List<InmuebleResumen> listarPorCreadoAscConCursor(
            @Param("estado") EstadoInmueble estado,
            @Param("tipo") TipoInmueble tipo,
            @Param("municipioPatron") String municipioPatron,
            @Param("precioMin") BigDecimal precioMin,
            @Param("precioMax") BigDecimal precioMax,
            @Param("habitacionesMin") Short habitacionesMin,
            @Param("destacado") Boolean destacado,
            @Param("cursorCreadoEn") Instant cursorCreadoEn,
            @Param("cursorId") Long cursorId,
            Pageable pageable);

    // ------------------------------------------------------------------
    // sort=precio,asc (issue #19 — sort en formato campo,direccion)
    // ------------------------------------------------------------------

    @Query(RESUMEN + FILTROS + """
            ORDER BY i.precio ASC, i.id ASC
            """)
    List<InmuebleResumen> listarPorPrecioAsc(
            @Param("estado") EstadoInmueble estado,
            @Param("tipo") TipoInmueble tipo,
            @Param("municipioPatron") String municipioPatron,
            @Param("precioMin") BigDecimal precioMin,
            @Param("precioMax") BigDecimal precioMax,
            @Param("habitacionesMin") Short habitacionesMin,
            @Param("destacado") Boolean destacado,
            Pageable pageable);

    /** Keyset: {@code (precio, id) > (?, ?)}. */
    @Query(RESUMEN + FILTROS + """
            AND i.precio >= :cursorPrecio
            AND (i.precio > :cursorPrecio OR i.id > :cursorId)
            ORDER BY i.precio ASC, i.id ASC
            """)
    List<InmuebleResumen> listarPorPrecioAscConCursor(
            @Param("estado") EstadoInmueble estado,
            @Param("tipo") TipoInmueble tipo,
            @Param("municipioPatron") String municipioPatron,
            @Param("precioMin") BigDecimal precioMin,
            @Param("precioMax") BigDecimal precioMax,
            @Param("habitacionesMin") Short habitacionesMin,
            @Param("destacado") Boolean destacado,
            @Param("cursorPrecio") BigDecimal cursorPrecio,
            @Param("cursorId") Long cursorId,
            Pageable pageable);

    // ------------------------------------------------------------------
    // sort=precio,desc (issue #19 — sort en formato campo,direccion)
    // ------------------------------------------------------------------

    @Query(RESUMEN + FILTROS + """
            ORDER BY i.precio DESC, i.id DESC
            """)
    List<InmuebleResumen> listarPorPrecioDesc(
            @Param("estado") EstadoInmueble estado,
            @Param("tipo") TipoInmueble tipo,
            @Param("municipioPatron") String municipioPatron,
            @Param("precioMin") BigDecimal precioMin,
            @Param("precioMax") BigDecimal precioMax,
            @Param("habitacionesMin") Short habitacionesMin,
            @Param("destacado") Boolean destacado,
            Pageable pageable);

    /** Keyset: {@code (precio, id) < (?, ?)}. */
    @Query(RESUMEN + FILTROS + """
            AND i.precio <= :cursorPrecio
            AND (i.precio < :cursorPrecio OR i.id < :cursorId)
            ORDER BY i.precio DESC, i.id DESC
            """)
    List<InmuebleResumen> listarPorPrecioDescConCursor(
            @Param("estado") EstadoInmueble estado,
            @Param("tipo") TipoInmueble tipo,
            @Param("municipioPatron") String municipioPatron,
            @Param("precioMin") BigDecimal precioMin,
            @Param("precioMax") BigDecimal precioMax,
            @Param("habitacionesMin") Short habitacionesMin,
            @Param("destacado") Boolean destacado,
            @Param("cursorPrecio") BigDecimal cursorPrecio,
            @Param("cursorId") Long cursorId,
            Pageable pageable);

    // ------------------------------------------------------------------

    @Query("""
            SELECT COUNT(i)
            FROM Inmueble i
            WHERE i.eliminadoEn IS NULL
            """ + FILTROS)
    long contar(
            @Param("estado") EstadoInmueble estado,
            @Param("tipo") TipoInmueble tipo,
            @Param("municipioPatron") String municipioPatron,
            @Param("precioMin") BigDecimal precioMin,
            @Param("precioMax") BigDecimal precioMax,
            @Param("habitacionesMin") Short habitacionesMin,
            @Param("destacado") Boolean destacado);

    // ------------------------------------------------------------------
    // issues #21 y #79 — listado del backoffice (OFFSET + borrados opcional)
    // ------------------------------------------------------------------

    /**
     * Proyección del listado admin: el mismo resumen que el público MÁS
     * {@code eliminadoEn}, que es lo que hace auditable el soft-delete.
     *
     * <p>El filtro de borrados va como PARÁMETRO porque aquí sí se pueden
     * incluir las filas con {@code eliminado_en}. A diferencia de las queries
     * públicas —que van al índice parcial {@code WHERE eliminado_en IS NULL}—
     * este predicado con parámetro no lo aprovecha: es el precio de poder
     * auditar los borrados, y el volumen del backoffice es corto (OFFSET sobre
     * páginas pequeñas, skill api-rest).</p>
     */
    String RESUMEN_ADMIN = """
            SELECT new es.manti.inmuebles.domain.InmuebleAdminResumen(
                i.id, i.titulo, i.precio, i.tipo, i.estado, i.superficieM2,
                i.habitaciones, i.banios, i.municipio, i.provincia, i.imagenUrl,
                i.destacado, i.lat, i.lng, i.createdAt, i.eliminadoEn)
            FROM Inmueble i
            WHERE (:incluyeEliminados = true OR i.eliminadoEn IS NULL)
            """;

    @Query(RESUMEN_ADMIN + FILTROS + """
            ORDER BY i.createdAt DESC, i.id DESC
            """)
    List<InmuebleAdminResumen> listarAdmin(
            @Param("estado") EstadoInmueble estado,
            @Param("tipo") TipoInmueble tipo,
            @Param("municipioPatron") String municipioPatron,
            @Param("precioMin") BigDecimal precioMin,
            @Param("precioMax") BigDecimal precioMax,
            @Param("habitacionesMin") Short habitacionesMin,
            @Param("destacado") Boolean destacado,
            @Param("incluyeEliminados") boolean incluyeEliminados,
            Pageable pageable);

    @Query("""
            SELECT COUNT(i)
            FROM Inmueble i
            WHERE (:incluyeEliminados = true OR i.eliminadoEn IS NULL)
            """ + FILTROS)
    long contarAdmin(
            @Param("estado") EstadoInmueble estado,
            @Param("tipo") TipoInmueble tipo,
            @Param("municipioPatron") String municipioPatron,
            @Param("precioMin") BigDecimal precioMin,
            @Param("precioMax") BigDecimal precioMax,
            @Param("habitacionesMin") Short habitacionesMin,
            @Param("destacado") Boolean destacado,
            @Param("incluyeEliminados") boolean incluyeEliminados);

    // ------------------------------------------------------------------
    // issue #96 — alertas de búsqueda
    // ------------------------------------------------------------------

    /**
     * Sólo lo nuevo desde la marca de agua de una alerta: predicado de
     * igualdad/rango sobre la PK ({@code i.id > :desdeId}) + {@code LIMIT},
     * recorrido ASCENDENTE por el índice primario — el plan corta en la primera
     * fila que cumple el límite, sin Sort y sin OFFSET (skill
     * consultas-eficientes).
     */
    @Query(RESUMEN + FILTROS + """
            AND i.id > :desdeId
            ORDER BY i.id ASC
            """)
    List<InmuebleResumen> listarNuevosDesde(
            @Param("estado") EstadoInmueble estado,
            @Param("tipo") TipoInmueble tipo,
            @Param("municipioPatron") String municipioPatron,
            @Param("precioMin") BigDecimal precioMin,
            @Param("precioMax") BigDecimal precioMax,
            @Param("habitacionesMin") Short habitacionesMin,
            @Param("destacado") Boolean destacado,
            @Param("desdeId") Long desdeId,
            Pageable pageable);

    /**
     * Mayor id del catálogo para inicializar la marca de agua de una alerta
     * nueva. Incluye los soft-delete: los ids son monotinos, así que basta con
     * conocer el mayor haya estado vigente o no.
     */
    @Query("SELECT COALESCE(MAX(i.id), 0) FROM Inmueble i")
    long maximoId();

    /** Detalle público: sólo anuncios vigentes. */
    Optional<Inmueble> findByIdAndEliminadoEnIsNull(Long id);
}
