package es.manti.shared.pagination;

/**
 * Límites de la paginación OFFSET del backoffice, en un único sitio.
 *
 * <p>Issue #155: la misma pareja {@code TAMANO_MAXIMO = 100} /
 * {@code PAGINA_MAXIMA = 10_000} estaba declarada byte a byte en
 * {@code GestionInmuebleService}, {@code GestionProfesionalService} y
 * {@code SolicitudService} — tres constantes que debían cambiar juntas o no
 * cambiar en absoluto. Compartirlas aquí (junto a {@link CursorPage}, el
 * envelope que devuelven esos listados) garantiza que el techo de OFFSET y el
 * tope de tamaño sean los mismos en todos los listados del monolito.</p>
 *
 * <p>Semántica: <b>sólo</b> los listados OFFSET del backoffice
 * ({@code ?page=&size=}). El clamp es {@code page 0..10.000} y
 * {@code size 1..100} (skill api-rest); los listados PÚBLICOS por cursor no
 * usan estos valores (van con su propio {@code limit}).</p>
 *
 * <p>Clase utilitaria sin estado: sólo constantes de compilación, así que
 * puede usarse en {@code Math.clamp} y en anotaciones.</p>
 */
public final class Paginacion {

    /** Tamaño máximo de página del listado admin: se acota a 1..100 (skill api-rest). */
    public static final int TAMANO_MAXIMO = 100;

    /** Índice máximo de página del listado admin: corta OFFSET profundos (issue #155). */
    public static final int PAGINA_MAXIMA = 10_000;

    private Paginacion() {
    }
}
