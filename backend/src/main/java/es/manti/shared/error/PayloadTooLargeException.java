package es.manti.shared.error;

/**
 * El cuerpo de la petición superó el máximo permitido al SER LEÍDO. La lanza el
 * stream contado de {@code BodySizeLimitFilter}, de modo que el límite también
 * alcanza a los cuerpos chunked (sin {@code Content-Length} declarada), que el
 * chequeo por cabecera no puede medir. {@link GlobalExceptionHandler} la responde
 * como 413 ProblemDetail con el MISMO type que el rechazo por cabecera
 * ({@code payload-too-large}).
 *
 * <p>El tope viaja en la propia excepción: la ruta de upload de la galería
 * (issue #18) admite 512 MB y su 413 debe decir 512 MB, no 256 KiB.</p>
 */
public class PayloadTooLargeException extends RuntimeException {

    private final long maximoBytes;

    public PayloadTooLargeException(long maximoBytes) {
        super(mensajeDe(maximoBytes));
        this.maximoBytes = maximoBytes;
    }

    /** Límite que se ha superado (para el detalle del ProblemDetail). */
    public long maximoBytes() {
        return maximoBytes;
    }

    /** Mensaje fijo del 413 con el límite formateado (256 KiB / 512 MB). */
    public static String mensajeDe(long maximoBytes) {
        return "El cuerpo de la petición supera el máximo permitido (" + formato(maximoBytes) + ")";
    }

    /** Formato legible: MBytes a partir de 1 MiB, KBytes por debajo. */
    public static String formato(long maximoBytes) {
        if (maximoBytes >= 1024 * 1024) {
            return (maximoBytes / (1024 * 1024)) + " MB";
        }
        return (maximoBytes / 1024) + " KiB";
    }
}
