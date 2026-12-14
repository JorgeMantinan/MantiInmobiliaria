package es.manti.shared.error;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * Construcción de {@link ProblemDetail} (RFC 9457) compartida por TODOS los
 * {@code @ControllerAdvice}: el genérico de {@code shared} y los específicos de
 * cada módulo ({@code InmuebleErrorAdvice}, {@code UsuarioErrorAdvice}).
 *
 * <p>Vive en {@code shared} porque sólo depende de Spring y del servlet: así los
 * advices de módulo pueden construir sus problemas <b>sin que {@code shared}
 * importe dominio de ningún módulo</b> (regla ArchUnit
 * {@code shared no depende de ..domain..}).</p>
 */
@Slf4j
public final class Problems {

    /** Mismo prefijo de tipo que usa {@link ProblemResponseWriter} (RFC 9457). */
    public static final String PROBLEMS_BASE = ProblemResponseWriter.PROBLEMS_BASE;

    private Problems() {
    }

    /**
     * @param status    estado HTTP
     * @param typeSlug  último tramo del {@code type} (p. ej. {@code no-encontrado})
     * @param title     título corto
     * @param detail    detalle legible (sólo mensajes fijos de dominio)
     * @param request   petición, para el {@code instance}
     */
    public static ProblemDetail crear(HttpStatus status, String typeSlug, String title,
                                      String detail, HttpServletRequest request) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(title);
        pd.setType(URI.create(PROBLEMS_BASE + typeSlug));
        URI instancia = instanciaSegura(request);
        if (instancia != null) {
            pd.setInstance(instancia);
        }
        return pd;
    }

    /**
     * {@code instance} de la RFC 9457 a partir de la ruta cruda de la petición.
     *
     * <p>{@code request.getRequestURI()} puede contener caracteres ilegales
     * para {@link URI#create} — {@code |}, espacios, {@code %} malformado...
     * que la firewall admite (sólo bloquea {@code ;}, {@code //}, {@code ..}...).
     * Si se dejara {@code URI.create} a secas, el PROPIO manejador de errores
     * lanzaría {@link IllegalArgumentException} y ocultaría el problema
     * original tras un 500 sin cuerpo (review PR #4, issue #14).</p>
     *
     * <p>Se intenta la ruta tal cual; si no parsea, se percent-codifican los
     * caracteres reservados. {@code instance} es opcional en RFC 9457, así que
     * como último recurso se omite en vez de reventar.</p>
     *
     * <p>Los caracteres NO-ASCII ({@code ñ}, {@code é}, CJK) no hacen fallar a
     * {@code URI.create} —sólo los ilegales ASCII—, pero una referencia URI
     * debe ser ASCII, así que se pasan por {@link URI#toASCIIString()}
     * ({@code /api/v1/rutañ} → {@code /api/v1/ruta%C3%B1}).</p>
     */
    private static URI instanciaSegura(HttpServletRequest request) {
        String ruta = request.getRequestURI();
        URI uri;
        try {
            uri = URI.create(ruta);
        } catch (IllegalArgumentException caracteres) {
            try {
                return UriComponentsBuilder.fromPath(ruta).build().encode().toUri();
            } catch (RuntimeException imposible) {
                log.debug("No se pudo construir el instance del ProblemDetail para {}", ruta);
                return null;
            }
        }
        String ascii = uri.toASCIIString();
        return ascii.equals(ruta) ? uri : URI.create(ascii);
    }

    /** Añade la lista de errores campo/mensaje que espera la API ({@code errors[]}). */
    public static ProblemDetail conErrores(HttpStatus status, String typeSlug, String title,
                                           String detail, HttpServletRequest request,
                                           List<Map<String, String>> errores) {
        ProblemDetail pd = crear(status, typeSlug, title, detail, request);
        pd.setProperty("errors", errores);
        return pd;
    }

    /** Atajo para un único error con campo. */
    public static Map<String, String> error(String campo, String mensaje) {
        return Map.of("field", campo == null ? "param" : campo, "message", mensaje);
    }
}
