package es.manti.inmuebles.infra.adapter;

import es.manti.inmuebles.application.MediaProperties;
import es.manti.inmuebles.domain.AlmacenamientoMediaException;
import es.manti.inmuebles.domain.AlmacenamientoMediaPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Escritura real de los archivos de la galería en el directorio configurado
 * ({@code manti.media.directorio}, por defecto {@code ../frontend/public/media}
 * relativo al cwd del backend, para que Next los sirva bajo {@code /media/...}).
 *
 * <p>La subcarpeta {@code inmuebles/<id>} se crea on demand; cualquier fallo de
 * E/S se traduce en {@link AlmacenamientoMediaException} (500 con mensaje
 * claro) en lugar de dejar filtrar un {@code IOException} con la ruta interna.</p>
 */
@Component
@RequiredArgsConstructor
public class AlmacenamientoMediaAdapter implements AlmacenamientoMediaPort {

    static final String CARPETA_PUBLICA = "inmuebles";

    private final MediaProperties propiedades;

    @Override
    public String guardar(Long inmuebleId, String nombre, InputStream contenido) {
        Path carpeta = Path.of(propiedades.directorio(), CARPETA_PUBLICA, String.valueOf(inmuebleId));
        Path destino = carpeta.resolve(nombre);
        try {
            Files.createDirectories(carpeta);
            Files.copy(contenido, destino, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new AlmacenamientoMediaException(e);
        }
        // La URL pública NO deriva del directorio configurado: es el contrato
        // /media/inmuebles/<id>/<nombre> que sirve el frontend siempre.
        return "/media/" + CARPETA_PUBLICA + "/" + inmuebleId + "/" + nombre;
    }
}
