package es.manti.inmuebles.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Propiedad de la galería multimedia (prefijo {@code manti.media} en
 * application.yml).
 *
 * @param directorio dónde escribe el backend los archivos subidos, RELATIVO al
 *                   cwd del backend ({@code ../frontend/public/media} por
 *                   defecto, para que Next los sirva bajo {@code /media/...}).
 *                   Tunneable con {@code MANTIMEDIA_DIR}.
 * @param maxBytes   tope de un archivo subido (512 MB: un vídeo de tour).
 *                   Es el MISMO límite que aplica {@code BodySizeLimitFilter}
 *                   a la ruta de upload, inyectado desde aquí para que exista
 *                   una sola fuente de verdad. Tunneable con
 *                   {@code MANTIMEDIA_MAX_BYTES}.
 */
@ConfigurationProperties(prefix = "manti.media")
public record MediaProperties(String directorio, long maxBytes) {
}
