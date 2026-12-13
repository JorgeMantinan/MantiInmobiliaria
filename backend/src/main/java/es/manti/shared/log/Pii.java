package es.manti.shared.log;

/**
 * Utilidades de PII para los logs del backend (issue #45).
 *
 * <p>Ningún aviso debe dejar datos identificativos completos: el email se
 * enmascara con {@link es.manti.shared.notificaciones.Emails#mascarar}
 * ({@code a***@dominio}) y los textos libres —municipio, nombre de contacto—
 * con {@link #mascararTexto}. La máscara conserva un prefijo suficiente para
 * diagnosticar en soporte ({@code Al***}) sin exponer el valor.</p>
 */
public final class Pii {

    /** Caracteres visibles antes de los asteriscos. */
    static final int PREFIJO = 2;

    /** Con menos de 2 caracteres ocultos el prefijo revelaría demasiado. */
    static final int MINIMO_LARGO = PREFIJO + 2;

    private Pii() {
    }

    /**
     * Texto identificativo para log: conserva los dos primeros caracteres y
     * oculta el resto ({@code Alcalá de Henares} → {@code Al***}).
     *
     * <p>Entradas nulas, en blanco o demasiado cortas quedan {@code ***}: no
     * se loguea NI el texto completo NI un prefijo que lo identifique entero.
     * Se recorta antes de enmascarar para que los espacios no consuman el
     * prefijo visible.</p>
     */
    public static String mascararTexto(String texto) {
        if (texto == null || texto.isBlank()) {
            return "***";
        }
        String limpio = texto.trim();
        return limpio.length() >= MINIMO_LARGO
                ? limpio.substring(0, PREFIJO) + "***"
                : "***";
    }
}
