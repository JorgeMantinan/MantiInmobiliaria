package es.manti.inmuebles.domain;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * Filtros del listado público. Todos opcionales.
 *
 * <p><b>Patrón real</b> (ver {@code InmuebleJpaRepository.FILTROS}): cada filtro
 * se emite SIEMPRE como {@code (:param IS NULL OR columna <op> :param)} en todas
 * las filas, y no se concatenan ramas según los parámetros nulos. Se hace así
 * porque:</p>
 * <ul>
 *   <li>hay UNA sola query por orden (2 órdenes con/sin cursor) en vez de 2⁷
 *       combinaciones, así el plan sigue siendo reutilizable;</li>
 *   <li>JDBC manda el parámetro con su tipo, así que la rama
 *       {@code (:param IS NULL)} se resuelve en el plan y no costea nada en la
 *       práctica.</li>
 * </ul>
 *
 * <p>Lo que NO se hace es comparar contra el literal {@code null}
 * ({@code columna = null}): eso evaluaría a {@code NULL} y excluiría filas por
 * accidente.</p>
 *
 * @param municipio valor del filtro: se recorta y pasa a minúsculas en el
 *                  constructor compacto para que el record sea una CLAVE DE
 *                  CACHÉ estable ({@code "Gijón"}, {@code " gijón "} y
 *                  {@code "GIJÓN"} son el mismo filtro); null o en blanco =
 *                  sin filtrar. El patrón LIKE (comodines, escape y
 *                  minúsculas) se sigue construyendo en infra
 *                  ({@code PatronMunicipio.de}), no aquí (issue #20)
 */
public record InmuebleFiltros(
        EstadoInmueble estado,
        TipoInmueble tipo,
        String municipio,
        BigDecimal precioMin,
        BigDecimal precioMax,
        Short habitacionesMin,
        Boolean destacado) {

    /**
     * Normaliza los precios para que el record sea una CLAVE DE CACHÉ estable
     * (issue #27): {@code 100000}, {@code 100000.0} y {@code 100000.00} son el
     * mismo filtro, pero {@code BigDecimal.equals} distingue la escala y
     * duplicaría las entradas de {@code ConteoInmueblesCache}. Se aplica
     * {@code stripTrailingZeros} y se fija {@code scale >= 0} para no mandar
     * notación científica ({@code 1E+5}) al bindeo JDBC. El valor numérico que
     * llega a la query no cambia.
     *
     * <p>El municipio se normaliza por el MISMO motivo (revisión PR132):
     * {@code "Gijón"}, {@code "GIJÓN"} y {@code " gijón "} describen el mismo
     * filtro, pero {@code String.equals} distingue mayúsculas y espacios y
     * cada variante tendría su propia entrada en la caché. Sólo cambia la
     * CLAVE: el patrón LIKE lo sigue construyendo {@code PatronMunicipio.de},
     * que ya recorta y plega a minúsculas, así que el resultado de la query
     * es idéntico.</p>
     */
    public InmuebleFiltros {
        precioMin = normalizarPrecio(precioMin);
        precioMax = normalizarPrecio(precioMax);
        municipio = normalizarMunicipio(municipio);
    }

    private static BigDecimal normalizarPrecio(BigDecimal precio) {
        if (precio == null) {
            return null;
        }
        BigDecimal sinCeros = precio.stripTrailingZeros();
        return sinCeros.scale() < 0 ? sinCeros.setScale(0) : sinCeros;
    }

    /** Recorta, pliega a minúsculas (Locale.ROOT: nada de reglas turcas) y vacío → null. */
    private static String normalizarMunicipio(String municipio) {
        if (municipio == null) {
            return null;
        }
        String recortado = municipio.trim();
        return recortado.isEmpty() ? null : recortado.toLowerCase(Locale.ROOT);
    }
}
