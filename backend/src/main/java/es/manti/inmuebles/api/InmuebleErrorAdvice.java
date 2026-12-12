package es.manti.inmuebles.api;

import es.manti.inmuebles.domain.AlmacenamientoMediaException;
import es.manti.inmuebles.domain.AlertaLimiteExcedidoException;
import es.manti.inmuebles.domain.AlertaNoEncontradaException;
import es.manti.inmuebles.domain.CursorInvalidoException;
import es.manti.inmuebles.domain.InmuebleMediaNoEncontradaException;
import es.manti.inmuebles.domain.InmuebleNoEncontradoException;
import es.manti.inmuebles.domain.InmuebleYaEliminadoException;
import es.manti.inmuebles.domain.MediaDemasiadoGrandeException;
import es.manti.inmuebles.domain.ParametroInvalidoException;
import es.manti.inmuebles.domain.SesionInvalidaException;
import es.manti.inmuebles.domain.TopeMediaAlcanzadoException;
import es.manti.shared.error.Problems;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.Map;

/**
 * Mapeo a ProblemDetail RFC 9457 de las excepciones de dominio de INMUEBLES.
 *
 * <p>Está acotado a {@code basePackages = "es.manti.inmuebles.api"} para que
 * {@code shared} (que sólo maneja errores genéricos y tiene un
 * {@code @ExceptionHandler(Exception.class)} de último recurso) no capture estas
 * excepciones: los advices se consultan en orden y éste va primero
 * ({@link Order}). Ver {@code ArquitecturaTest} — {@code shared} no depende de
 * {@code ..domain..}.</p>
 *
 * <p>Mensajes fijos del dominio: no se filtra ningún dato interno.</p>
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "es.manti.inmuebles.api")
public class InmuebleErrorAdvice {

    /** Detalle de un anuncio inexistente o ya eliminado (soft-delete). */
    @ExceptionHandler(InmuebleNoEncontradoException.class)
    public ProblemDetail noEncontrado(InmuebleNoEncontradoException e, HttpServletRequest request) {
        return Problems.crear(HttpStatus.NOT_FOUND, "no-encontrado",
                "No encontrado", e.getMessage(), request);
    }

    /**
     * Media inexistente o de OTRO inmueble (owner-scoped, issue #18): 404, nunca
     * 403 — no se revela la existencia de un {@code mediaId} ajeno.
     */
    @ExceptionHandler(InmuebleMediaNoEncontradaException.class)
    public ProblemDetail mediaNoEncontrada(InmuebleMediaNoEncontradaException e,
                                           HttpServletRequest request) {
        return Problems.crear(HttpStatus.NOT_FOUND, "no-encontrado",
                "No encontrado", e.getMessage(), request);
    }

    /**
     * Techo de la galería por inmueble alcanzado (100 filas): 409 con un type
     * propio, igual que las alertas — no es un error del request, es una cuota
     * a la que se llega borrando elementos (review PR #125).
     */
    @ExceptionHandler(TopeMediaAlcanzadoException.class)
    public ProblemDetail topeMediaAlcanzado(TopeMediaAlcanzadoException e,
                                            HttpServletRequest request) {
        return Problems.crear(HttpStatus.CONFLICT, "tope-media-alcanzado",
                "Límite de galería alcanzado", e.getMessage(), request);
    }

    /**
     * El archivo supera el tope del upload (512 MB): 413 con el MISMO type que
     * el rechazo del filtro de cuerpo ({@code payload-too-large}).
     */
    @ExceptionHandler(MediaDemasiadoGrandeException.class)
    public ProblemDetail archivoDemasiadoGrande(MediaDemasiadoGrandeException e,
                                                HttpServletRequest request) {
        return Problems.crear(HttpStatus.CONTENT_TOO_LARGE, "payload-too-large",
                "Cuerpo demasiado grande", e.getMessage(), request);
    }

    /**
     * No se pudo escribir en el directorio de medios (permisos/espacio): 500
     * con mensaje claro, sin volcar la ruta interna (va al log).
     */
    @ExceptionHandler(AlmacenamientoMediaException.class)
    public ProblemDetail almacenamientoNoDisponible(AlmacenamientoMediaException e,
                                                    HttpServletRequest request) {
        log.error("No se pudo guardar el archivo de medios en {}", request.getRequestURI(), e);
        return Problems.crear(HttpStatus.INTERNAL_SERVER_ERROR, "error-interno",
                "Error interno", e.getMessage(), request);
    }

    /** Backoffice escribiendo sobre un anuncio borrado: 409. */
    @ExceptionHandler(InmuebleYaEliminadoException.class)
    public ProblemDetail yaEliminado(InmuebleYaEliminadoException e, HttpServletRequest request) {
        return Problems.crear(HttpStatus.CONFLICT, "inmueble-ya-eliminado",
                "Inmueble ya eliminado", e.getMessage(), request);
    }

    /**
     * Alerta inexistente o de OTRO usuario (owner-scoped): 404, nunca 403 —
     * no se revela la existencia de un id ajeno (issue #96).
     */
    @ExceptionHandler(AlertaNoEncontradaException.class)
    public ProblemDetail alertaNoEncontrada(AlertaNoEncontradaException e,
                                            HttpServletRequest request) {
        return Problems.crear(HttpStatus.NOT_FOUND, "no-encontrado",
                "No encontrado", e.getMessage(), request);
    }

    /** Techo de alertas por usuario alcanzado (A04): 409, retry con borrado. */
    @ExceptionHandler(AlertaLimiteExcedidoException.class)
    public ProblemDetail alertaLimiteExcedido(AlertaLimiteExcedidoException e,
                                              HttpServletRequest request) {
        return Problems.crear(HttpStatus.CONFLICT, "alertas-limite-excedido",
                "Límite de alertas alcanzado", e.getMessage(), request);
    }

    /** Token autenticado pero con un {@code sub} no utilizable → 401. */
    @ExceptionHandler(SesionInvalidaException.class)
    public ProblemDetail sesionInvalida(SesionInvalidaException e, HttpServletRequest request) {
        return Problems.crear(HttpStatus.UNAUTHORIZED, "no-autenticado",
                "No autenticado", e.getMessage(), request);
    }

    /**
     * Query params de negocio inválidos del listado: cursor corrupto/emitido con
     * otro orden, {@code sort} no admitido o rangos inválidos
     * ({@code precioMin > precioMax}, precios negativos, habitaciones &lt; 0).
     */
    @ExceptionHandler({CursorInvalidoException.class, ParametroInvalidoException.class})
    public ProblemDetail parametroDeListado(RuntimeException e, HttpServletRequest request) {
        Map<String, String> error = e instanceof ParametroInvalidoException p
                ? Problems.error(p.parametro(), p.motivo())
                : Problems.error("cursor", e.getMessage());
        return Problems.conErrores(HttpStatus.BAD_REQUEST, "parametro-invalido",
                "Parámetro inválido", e.getMessage(), request, List.of(error));
    }
}
