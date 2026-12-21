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
 * {@code manti_test} clasico. En CI solo el job {@code backend} la define a
 * proposito ({@code MANTI_TEST_DB_SUFFIX=-wt1}) para ejercitar este wiring en
 * cada PR.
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

    /**
     * Maximo tamano del sufijo normalizado (63 - 10 de "manti_test" - 1 de
     * holgura). Mas alla se rechaza en vez de truncar: dos sufijos largos
     * distintos podrian truncarse al mismo nombre y compartir BD sin querer.
     */
    private static final int LIMITE_SUFIJO = 52;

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
     *
     * @throws IllegalArgumentException si el sufijo supera {@value #LIMITE_SUFIJO}
     *         caracteres (en vez de truncar: dos sufijos largos distintos
     *         podrian truncarse al mismo nombre y compartir BD sin querer)
     */
    static String normalizar(String bruto) {
        if (bruto == null || bruto.isBlank()) {
            return "";
        }
        String limpio = bruto.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_");
        if (!limpio.startsWith("_")) {
            limpio = "_" + limpio;
        }
        if (limpio.length() > LIMITE_SUFIJO) {
            throw new IllegalArgumentException(
                    "El sufijo de la BD de tests '" + bruto + "' mide " + limpio.length()
                            + " caracteres tras normalizar (max " + LIMITE_SUFIJO
                            + "): acortalo para evitar colisiones por truncado.");
        }
        return limpio;
    }

    /**
     * Concatena base + sufijo. No recorta: valida que el resultado entre en el
     * limite de 63 bytes de PostgreSQL y falla claro si no.
     */
    public static String aplicarSufijo(String base, String sufijoNormalizado) {
        if (sufijoNormalizado == null || sufijoNormalizado.isEmpty()) {
            return base;
        }
        if (sufijoNormalizado.length() > LIMITE_SUFIJO) {
            throw new IllegalArgumentException(
                    "El sufijo de la BD de tests mide " + sufijoNormalizado.length()
                            + " caracteres (max " + LIMITE_SUFIJO + ").");
        }
        String resultado = base + sufijoNormalizado;
        if (resultado.length() > LIMITE_IDENTIFICADOR) {
            throw new IllegalArgumentException(
                    "La BD de tests '" + resultado + "' supera los " + LIMITE_IDENTIFICADOR
                            + " caracteres de un identificador PostgreSQL.");
        }
        return resultado;
    }

    /** Base esperada por la suite: {@code manti_test} + sufijo activo. */
    public static String baseEsperada(String sufijoNormalizado) {
        return aplicarSufijo(BASE_DEFECTO, sufijoNormalizado);
    }

    /**
     * Reescribe el segmento de base de datos de una URL JDBC con el sufijo
     * aplicado, conservando host, puerto y la query completa
     * ({@code ?sslrootcert=/ruta/ca.pem}, con sus propias barras: la query se
     * separa ANTES de buscar la ultima {@code /}). Sufijo vacio &rarr; URL identica.
     */
    public static String aplicarSufijoEnUrl(String url, String sufijoNormalizado) {
        if (url == null || sufijoNormalizado == null || sufijoNormalizado.isEmpty()) {
            return url;
        }
        int inicioQuery = url.indexOf('?');
        String ruta = inicioQuery >= 0 ? url.substring(0, inicioQuery) : url;
        String query = inicioQuery >= 0 ? url.substring(inicioQuery) : "";
        int inicioBase = ruta.lastIndexOf('/');
        if (inicioBase < 0 || inicioBase == ruta.length() - 1) {
            return url; // URL sin segmento de base: no tocar
        }
        String base = ruta.substring(inicioBase + 1);
        return ruta.substring(0, inicioBase + 1) + aplicarSufijo(base, sufijoNormalizado) + query;
    }
}
