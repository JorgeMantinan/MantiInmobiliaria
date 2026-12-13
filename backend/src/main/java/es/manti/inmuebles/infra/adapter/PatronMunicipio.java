package es.manti.inmuebles.infra.adapter;

import java.util.Locale;

/**
 * Construcción del patrón de municipio para
 * {@code LOWER(municipio) LIKE ? ESCAPE '!'} (issue #20).
 *
 * <p>El escape LIKE es SINTAXIS SQL: vive en infra, nunca en application ni en
 * domain — el puerto {@code InmuebleRepository} recibe el municipio CRUDO que
 * introduce el usuario y sólo aquí se convierte en parámetro de query.</p>
 *
 * <p>Se recorta, se escapan los comodines del LIKE y se envuelve en {@code %};
 * el plegado de mayúsculas se hace AQUÍ ({@code toLowerCase}) y no con
 * {@code LOWER(:p)} en la query: Hibernate no infiere el tipo JDBC de un
 * parámetro dentro de una función y lo bindea como {@code JAVA_OBJECT}
 * (null → bytea en pgjdbc), lo que rompía el listado sin filtros con
 * {@code function lower(bytea) does not exist}. El escape va antes porque
 * {@code toLowerCase} no altera {@code '!'}.</p>
 */
public final class PatronMunicipio {

    private PatronMunicipio() {
    }

    /**
     * @param municipio valor crudo del filtro; null o en blanco = sin filtrar
     * @return {@code %valor%} en minúsculas con los comodines escapados
     *         ({@code %}, {@code _} y {@code !} precedidos de {@code !}), o
     *         null si no hay filtro
     */
    public static String de(String municipio) {
        if (municipio == null || municipio.isBlank()) {
            return null;
        }
        String limpio = municipio.trim();
        String escapado = limpio.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%" + escapado.toLowerCase(Locale.ROOT) + "%";
    }
}
