package es.manti.support;

import java.util.Locale;

import org.springframework.core.env.Environment;

/**
 * Nombres de la BD de tests con sufijo OPCIONAL por worktree.
 *
 * <p>Motivo (contexto del repo): varios agentes corren {@code verify} en
 * paralelo sobre worktrees embebidos en {@code worktrees/} y, sin aislamiento,
 * se pisan: "too many connection slots" en el PostgreSQL compartido y suites
 * que borran los datos de otra (DROP/CREATE de {@code reset-test-db.ps1}).
 * Cada worktree puede declarar su propio sufijo con la variable de entorno
 * {@code MANTI_TEST_DB_SUFFIX} (o la propiedad {@code manti.test.db.suffix},
 * o {@code -Dmanti.test.db.suffix=...}): la BD pasa a ser {@code manti_test}
 * + sufijo, p. ej. {@code -wt1} &rarr; {@code manti_test_wt1}.
 *
 * <p><b>Sin la variable, NADA cambia</b>: la suite sigue usando
 * {@code manti_test} clasico y el CI (que no la define) queda intacto.
 * Por eso el sufijo es SIEMPRE explicito por entorno y nunca se deriva solo
 * del path del worktree (una sorpresa asi romperia comportamiento asumido).
 *
 * <p>El rol {@code manti_test} es compartido por todos los worktrees (mismo
 * password de test, no un secreto real): solo la BD cambia, que es donde viven
 * los datos que no deben pisarse.
 */
public final class TestDatabaseNombres {

    /**
     * Propiedad con el sufijo. Relaxed-binding de Spring: tambien se lee de la
     * variable de entorno {@code MANTI_TEST_DB_SUFFIX} o de la system property
     * {@code manti.test.db.suffix}.
     */
    public static final String SUFIJO_PROPIEDAD = "manti.test.db.suffix";

    /** Base por defecto de la suite (application-test.yml y CI). */
    public static final String BASE_DEFECTO = "manti_test";

    /** Rol propio de la suite: compartido entre worktrees, no se sufija. */
    public static final String ROL_DEFECTO = "manti_test";

    /** Limite de identificador PostgreSQL (bytes): sufijo acotado por eso. */
    private static final int LIMITE_IDENTIFICADOR = 63;

    private TestDatabaseNombres() {
    }

    /** Sufijo normalizado activo en el entorno ("" si no hay). */
    public static String sufijoDe(Environment env) {
        return normalizar(env == null ? null : env.getProperty(SUFIJO_PROPIEDAD, ""));
    }

    /**
     * Normaliza el sufijo crudo a un fragmento de identificador SQL seguro:
     * minusculas, todo lo que no sea {@code [a-z0-9_]} pasa a {@code _} (asi
     * {@code -wt1} &rarr; {@code _wt1} y {@code -wt-x} &rarr; {@code _wt_x}) y
     * se garantiza el guion bajo inicial para separarlo de {@code manti_test}.
     * Un valor que solo traiga basura ({@code "'; DROP ...--"}) resulta en un
     * identificador inocuo, nunca en SQL inyectable.
     */
    static String normalizar(String bruto) {
        if (bruto == null || bruto.isBlank()) {
            return "";
        }
        String limpio = bruto.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_");
        if (!limpio.startsWith("_")) {
            limpio = "_" + limpio;
        }
        return limpio;
    }

    /**
     * Concatena base + sufijo respetando el limite de 63 bytes de PostgreSQL
     * (recorta el SUFIJO, nunca la base).
     */
    public static String aplicarSufijo(String base, String sufijoNormalizado) {
        if (sufijoNormalizado == null || sufijoNormalizado.isEmpty()) {
            return base;
        }
        String resultado = base + sufijoNormalizado;
        return resultado.length() > LIMITE_IDENTIFICADOR
                ? resultado.substring(0, LIMITE_IDENTIFICADOR)
                : resultado;
    }

    /** Base esperada por la suite: {@code manti_test} + sufijo activo. */
    public static String baseEsperada(String sufijoNormalizado) {
        return aplicarSufijo(BASE_DEFECTO, sufijoNormalizado);
    }

    /**
     * Reescribe el segmento de base de datos de una URL JDBC con el sufijo
     * aplicado, conservando host, puerto y parametros de opcion
     * ({@code ?ssl=false}). Sufijo vacio &rarr; URL identica.
     */
    public static String aplicarSufijoEnUrl(String url, String sufijoNormalizado) {
        if (url == null || sufijoNormalizado == null || sufijoNormalizado.isEmpty()) {
            return url;
        }
        int inicio = url.lastIndexOf('/') + 1;
        if (inicio <= 0) {
            return url; // URL sin segmento de base: no tocar
        }
        String resto = url.substring(inicio);
        int interrogacion = resto.indexOf('?');
        String base = interrogacion >= 0 ? resto.substring(0, interrogacion) : resto;
        String opciones = interrogacion >= 0 ? resto.substring(interrogacion) : "";
        return url.substring(0, inicio) + aplicarSufijo(base, sufijoNormalizado) + opciones;
    }
}
