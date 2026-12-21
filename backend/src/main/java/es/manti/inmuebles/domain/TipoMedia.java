package es.manti.inmuebles.domain;

import java.util.Locale;
import java.util.Set;

/**
 * Tipo de un elemento de la galería de un inmueble ({@code inmueble_media}.
 *
 * <p>El tipo de un archivo SUBIDO se deriva de su extensión, nunca del
 * {@code Content-Type} que declara el cliente (que puede mentir): sólo se
 * admiten formatos de imagen que el portal sirve como {@code webp} y formatos
 * de vídeo de tour que reproduce el navegador.</p>
 */
public enum TipoMedia {

    /** Imagen de la galería (webp, jpg, jpeg, png). */
    FOTO,

    /** Vídeo (mp4, webm): tour virtual del inmueble. */
    VIDEO;

    /** Extensiones de imagen admitidas, en minúsculas y sin punto. */
    public static final Set<String> EXTENSIONES_FOTO = Set.of("webp", "jpg", "jpeg", "png");

    /** Extensiones de vídeo admitidas, en minúsculas y sin punto. */
    public static final Set<String> EXTENSIONES_VIDEO = Set.of("mp4", "webm");

    /** ¿La extensión (minúsculas, sin punto) pertenece a algún formato admitido? */
    public static boolean extensionAdmitida(String extension) {
        return EXTENSIONES_FOTO.contains(extension) || EXTENSIONES_VIDEO.contains(extension);
    }

    /**
     * Tipo derivado de la extensión. Sólo se invoca DESPUÉS de
     * {@link #extensionAdmitida(String)}, por lo que el {@code default} es
     * inalcanzable en el flujo real y lanza en lugar de clasificar a ciegas.
     */
    public static TipoMedia desdeExtension(String extension) {
        String ext = extension == null ? "" : extension.toLowerCase(Locale.ROOT);
        if (EXTENSIONES_VIDEO.contains(ext)) {
            return VIDEO;
        }
        if (EXTENSIONES_FOTO.contains(ext)) {
            return FOTO;
        }
        throw new IllegalArgumentException("Extensión no admitida: " + extension);
    }
}
