package es.manti.inmuebles.domain;

/**
 * El archivo supera el tope de tamaño del upload (512 MB por defecto:
 * {@code manti.media.max-bytes}): 413 ProblemDetail. Sólo lo lanza el servicio
 * de media; el filtro de cuerpo rechaza antes por {@code Content-Length}.
 */
public class MediaDemasiadoGrandeException extends RuntimeException {

    public MediaDemasiadoGrandeException(long maximoBytes) {
        super("El archivo supera el máximo permitido ("
                + (maximoBytes / (1024 * 1024)) + " MB)");
    }
}
