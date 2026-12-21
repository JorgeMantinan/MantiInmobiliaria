package es.manti.inmuebles.infra.adapter;

import es.manti.inmuebles.application.MediaProperties;
import es.manti.inmuebles.domain.AlmacenamientoMediaException;
import es.manti.inmuebles.domain.AlmacenamientoMediaPort;
import lombok.extern.slf4j.Slf4j;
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
 *
 * <p>El directorio se resuelve a ABSOLUTO y normalizado UNA sola vez, en la
 * construcción del bean: así no depende del cwd del hilo que llame ni de un
 * cambio de directorio posterior, y todas las operaciones comparan rutas ya
 * normalizadas.</p>
 */
@Slf4j
@Component
public class AlmacenamientoMediaAdapter implements AlmacenamientoMediaPort {

    static final String CARPETA_PUBLICA = "inmuebles";

    /** Prefijo de la ruta pública: lo que sobra es la ruta relativa al directorio. */
    static final String PREFIJO_RUTA_PUBLICA = "/media/";

    private final MediaProperties propiedades;

    /** Directorio base absoluto y normalizado (ver javadoc de la clase). */
    private final Path base;

    public AlmacenamientoMediaAdapter(MediaProperties propiedades) {
        this.propiedades = propiedades;
        // Resuelto en la construcción del bean: el cwd posterior no lo afecta.
        this.base = Path.of(propiedades.directorio()).toAbsolutePath().normalize();
    }

    @Override
    public String guardar(Long inmuebleId, String nombre, InputStream contenido) {
        Path carpeta = base.resolve(CARPETA_PUBLICA).resolve(String.valueOf(inmuebleId));
        Path destino = carpeta.resolve(nombre);
        try {
            Files.createDirectories(carpeta);
            Files.copy(contenido, destino, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new AlmacenamientoMediaException(e);
        }
        // La URL pública NO deriva del directorio configurado: es el contrato
        // /media/inmuebles/<id>/<nombre> que sirve el frontend siempre.
        return PREFIJO_RUTA_PUBLICA + CARPETA_PUBLICA + "/" + inmuebleId + "/" + nombre;
    }

    @Override
    public boolean existe(String ruta) {
        Path absoluto = resolver(ruta);
        return absoluto != null && Files.isRegularFile(absoluto);
    }

    /** Best-effort: sólo se usa para deshacer una subida cuyo INSERT falló. */
    @Override
    public void eliminar(String ruta) {
        Path absoluto = resolver(ruta);
        if (absoluto == null) {
            return;
        }
        try {
            Files.deleteIfExists(absoluto);
        } catch (IOException e) {
            log.warn("No se pudo retirar el archivo {} tras un fallo de alta: {}",
                    absoluto.getFileName(), e.getMessage());
        }
    }

    /**
     * Ruta pública {@code /media/...} → ruta absoluta DENTRO del directorio;
     * {@code null} si no es una ruta de medios o si, normalizada, se sale del
     * directorio (defensa ante traversal, p. ej. {@code /media/../...}).
     */
    private Path resolver(String ruta) {
        if (ruta == null || !ruta.startsWith(PREFIJO_RUTA_PUBLICA)) {
            return null;
        }
        String relativa = ruta.substring(PREFIJO_RUTA_PUBLICA.length());
        Path absoluta = base.resolve(relativa).normalize();
        return absoluta.startsWith(base) ? absoluta : null;
    }
}
