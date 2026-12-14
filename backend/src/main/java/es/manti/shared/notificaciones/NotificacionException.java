package es.manti.shared.notificaciones;

import java.time.Duration;

/**
 * Fallo al enviar una notificación por un canal externo (Brevo/Telegram).
 *
 * <p>El despachador distingue dos clases de error:</p>
 * <ul>
 *   <li><b>reintentables</b> (caída de red, 5xx, timeout): la fila vuelve a
 *       {@code PENDIENTE} hasta 3 intentos y después cae a {@code FALLIDA}.</li>
 *   <li><b>definitivas</b> (credencial ausente o rechazada por el proveedor):
 *       reintentar no arregla nada, así que la fila pasa a {@code FALLIDA} en
 *       el primer intento y se guarda el error para diagnóstico.</li>
 * </ul>
 *
 * <p><b>Cuota del proveedor (issue #44).</b> El 429/402 de Brevo viaja con
 * {@link #espera()}: una espera sugerida (cabecera {@code Retry-After} si la
 * trae). El despachador NO quema intentos en ese caso —corta la pasada y
 * reintentará cuando pase la espera—, porque agotar la cuota no debe dejar el
 * canal muerto para siempre.</p>
 */
public class NotificacionException extends RuntimeException {

    private final boolean reintentable;

    /** Espera sugerida por el proveedor antes de reintentar (NULL si no la hay). */
    private final Duration espera;

    private NotificacionException(String mensaje, boolean reintentable, Duration espera) {
        super(mensaje);
        this.reintentable = reintentable;
        this.espera = espera;
    }

    public static NotificacionException reintentable(String mensaje) {
        return new NotificacionException(mensaje, true, null);
    }

    /** Fallo reintentable con espera sugerida (cuota: 429/402 con Retry-After). */
    public static NotificacionException reintentable(String mensaje, Duration espera) {
        return new NotificacionException(mensaje, true, espera);
    }

    public static NotificacionException definitiva(String mensaje) {
        return new NotificacionException(mensaje, false, null);
    }

    public boolean esReintentable() {
        return reintentable;
    }

    /** Espera antes de reintentar, o NULL si el fallo no sugiere ninguna. */
    public Duration espera() {
        return espera;
    }
}
