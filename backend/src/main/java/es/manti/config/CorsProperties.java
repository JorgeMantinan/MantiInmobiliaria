package es.manti.config;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Allowlist de orígenes CORS (prefijo {@code manti.cors}).
 * Acepta orígenes exactos ({@code https://app.manti.es}) y patrones de origen
 * ({@code https://mantiinmobiliaria-*-manti.vercel.app}, issue #56) para que los
 * previews del frontend no queden fuera del CORS.
 * {@code *} con credenciales está prohibido (Spring lo rechaza y además
 * permitiría robar cookies): un patrón debe acotarse a un subconjunto
 * explícito de dominio — ver {@link #validarPatron(String)} (ancla tras el
 * comodín en dominios de plataforma compartida). La validación es fail-fast al
 * arrancar y se loguea la allowlist efectiva (URLs públicas, sin secretos).
 */
@Slf4j
@ConfigurationProperties(prefix = "manti.cors")
public record CorsProperties(List<String> allowedOrigins) {

    private static final Pattern LOCALHOST = Pattern.compile("^localhost(:\\d+)?$");

    /**
     * Host de un patrón: etiquetas alfanuméricas (también con {@code *})
     * separadas por punto y con al menos dos etiquetas. Rechaza {@code https://*}
     * (sin punto) y basura como {@code https://manti*host!.com}.
     */
    private static final Pattern HOST_PATRON = Pattern.compile(
            "^[a-z0-9*-]+(\\.[a-z0-9*-]+)+$", Pattern.CASE_INSENSITIVE);

    private static final String ESQUEMA_HTTPS = "https://";

    /**
     * Dominios de plataforma GRATUITA compartida por terceros: cualquier
     * persona puede crear un proyecto y obtener un subdominio, así que un
     * patrón sin ancla ({@code https://*.vercel.app}) sería reclamable por un
     * atacante (review de seguridad del PR #166). En estos dominios el patrón
     * exige un segmento literal tras el {@code *}, antes del sufijo.
     */
    private static final List<String> DOMINIOS_COMPARTIDOS = List.of(
            "vercel.app", "netlify.app", "pages.dev", "github.io", "web.app",
            "herokuapp.com", "onrender.com", "fly.dev",
            "workers.dev", "deno.dev", "surge.sh", "firebaseapp.com",
            "appspot.com", "azurewebsites.net", "railway.app", "github.dev",
            "replit.dev", "glitch.me", "ngrok.app");

    @PostConstruct
    void validarConfiguracion() {
        log.info("CORS allowlist efectiva: {}", origenesNormalizados());
    }

    /**
     * Allowlist normalizada, lista para {@code CorsConfiguration#setAllowedOriginPatterns}:
     * los patrones y los orígenes exactos conviven (un origen exacto sin
     * {@code *} también es un patrón válido para Spring). Normalización:
     * {@code localhost[:puerto]} sin esquema se completa a {@code http://}, se
     * elimina la barra final del host y TODO se pasa a minúsculas (los host
     * son case-insensitive; así la comparación con el header {@code Origin}
     * es estable, como era con el {@code equalsIgnoreCase} de
     * {@code setAllowedOrigins}).
     *
     * @throws IllegalStateException si la allowlist está vacía, contiene
     *                               {@code *} suelto, un origen sin esquema o
     *                               un patrón malformado
     */
    public List<String> origenesNormalizados() {
        if (allowedOrigins == null || allowedOrigins.isEmpty()) {
            throw new IllegalStateException(
                    "manti.cors.allowed-origins (ALLOWED_ORIGINS) no puede estar vacío");
        }
        List<String> normalizados = new ArrayList<>(allowedOrigins.size());
        for (String origenCrudo : allowedOrigins) {
            String origen = origenCrudo == null ? "" : origenCrudo.trim();
            if (origen.isEmpty()) {
                throw new IllegalStateException(
                        "manti.cors.allowed-origins (ALLOWED_ORIGINS) contiene un origen vacío");
            }
            origen = sinBarraFinal(origen).toLowerCase(Locale.ROOT);
            if ("*".equals(origen)) {
                throw new IllegalStateException(
                        "manti.cors.allowed-origins nunca puede contener '*' con allowCredentials=true");
            }
            if (origen.contains("*")) {
                validarPatron(origen);
                normalizados.add(origen);
            } else if (origen.startsWith("http://") || origen.startsWith(ESQUEMA_HTTPS)) {
                normalizados.add(origen);
            } else if (LOCALHOST.matcher(origen).matches()) {
                normalizados.add("http://" + origen);
            } else {
                throw new IllegalStateException(
                        "Origen CORS sin esquema http(s): '" + origen + "' (ejemplo: https://app.manti.es)");
            }
        }
        return List.copyOf(normalizados);
    }

    /**
     * Sólo los orígenes EXACTOS de la allowlist (los que NO contienen
     * {@code *}), ya normalizados en minúsculas.
     *
     * <p>Lo usan los endpoints con cookie de refresh
     * ({@link es.manti.usuarios.infra.filter.CookieEndpointOriginFilter},
     * review de seguridad del PR #166): ningún patrón — ni siquiera el
     * anclado al scope {@code -manti} — da acceso a {@code /refresh} y
     * {@code /logout}.</p>
     */
    public List<String> origenesExactos() {
        return origenesNormalizados().stream()
                .filter(origen -> !origen.contains("*"))
                .toList();
    }

    /**
     * Valida una entrada que contiene {@code *} (patrón de origen, issue #56).
     *
     * <p>Criterio — sólo se admite un patrón EXPLÍCITO y acotado:</p>
     * <ul>
     *   <li>Sólo {@code https://}: los previews del frontend son https y un
     *       patrón {@code http://*} abriría cualquier origen inseguro.</li>
     *   <li>El host son etiquetas separadas por punto con al menos dos
     *       etiquetas: rechaza {@code *} suelto (ya cubierto antes),
     *       {@code https://*} y basura.</li>
     *   <li>Las DOS últimas etiquetas del host deben ser LITERALES (sin
     *       {@code *}): el comodín sólo puede afectar subdominios, nunca el
     *       dominio raíz/registrable — evita patrones como
     *       {@code https://*.com} que casarían con cualquier web.</li>
     *   <li>En dominios de plataforma compartida (review de seguridad PR #166)
     *       el patrón debe anclar un segmento literal DESPUÉS del {@code *}
     *       y antes del sufijo (forma {@code literal-*-literal.sufijo}): si no,
     *       cualquier tercero con cuenta gratuita reclamaría el origen
     *       (p. ej. {@code https://*.vercel.app} → proyecto
     *       {@code mantiinmobiliaria-evil}).</li>
     * </ul>
     *
     * <p>Válidos: {@code https://mantiinmobiliaria-*-manti.vercel.app}
     * (preview de Vercel: {@code -manti} es el scope/equipo, único en
     * Vercel), {@code https://*.app.manti.es}.</p>
     */
    private static void validarPatron(String origen) {
        if (!origen.startsWith(ESQUEMA_HTTPS)) {
            throw new IllegalStateException(
                    "Patrón de origen CORS inválido '" + origen + "': sólo se admiten"
                            + " patrones https:// (ejemplo: https://mantiinmobiliaria-*-manti.vercel.app)");
        }
        String host = origen.substring(ESQUEMA_HTTPS.length());
        if (!HOST_PATRON.matcher(host).matches()) {
            throw new IllegalStateException(
                    "Patrón de origen CORS inválido '" + origen + "': el host debe tener"
                            + " al menos dos etiquetas (ejemplo: https://mantiinmobiliaria-*-manti.vercel.app)");
        }
        int ultimaEtiqueta = host.lastIndexOf('.');
        int penultimaEtiqueta = host.lastIndexOf('.', ultimaEtiqueta - 1);
        if (host.substring(penultimaEtiqueta + 1).contains("*")) {
            throw new IllegalStateException(
                    "Patrón de origen CORS inválido '" + origen + "': el comodín '*' sólo"
                            + " puede estar en subdominios, las dos últimas etiquetas del"
                            + " host deben ser literales (no vale https://*.com)");
        }
        exigirAnclaEnDominioCompartido(origen, host);
    }

    /** En dominio de plataforma compartida, ancla literal tras el {@code *}. */
    private static void exigirAnclaEnDominioCompartido(String origen, String host) {
        for (String compartido : DOMINIOS_COMPARTIDOS) {
            String sufijo = "." + compartido;
            if (!host.endsWith(sufijo)) {
                continue;
            }
            String prefijo = host.substring(0, host.length() - sufijo.length());
            int ultimoComodin = prefijo.lastIndexOf('*');
            if (ultimoComodin < 0 || ultimoComodin == prefijo.length() - 1) {
                throw new IllegalStateException(
                        "Patrón de origen CORS inválido '" + origen + "': '" + compartido
                                + "' es un dominio compartido por terceros; el patrón debe"
                                + " anclar un segmento literal DESPUÉS del '*' antes del"
                                + " sufijo (ejemplo: https://mantiinmobiliaria-*-manti.vercel.app)");
            }
        }
    }

    /**
     * Quita la barra final del host (la barra de esquema {@code https://} no se
     * toca): sólo se elimina si hay al menos un carácter de host antes de ella.
     */
    private static String sinBarraFinal(String origen) {
        int finEsquema = origen.indexOf("://");
        if (!origen.endsWith("/") || finEsquema < 0 || finEsquema + 3 > origen.length() - 1) {
            return origen;
        }
        return origen.substring(0, origen.length() - 1);
    }
}
