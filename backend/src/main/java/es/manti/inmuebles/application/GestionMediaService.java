package es.manti.inmuebles.application;

import es.manti.inmuebles.domain.AlmacenamientoMediaException;
import es.manti.inmuebles.domain.AlmacenamientoMediaPort;
import es.manti.inmuebles.domain.Inmueble;
import es.manti.inmuebles.domain.InmuebleMedia;
import es.manti.inmuebles.domain.InmuebleMediaNoEncontradaException;
import es.manti.inmuebles.domain.InmuebleMediaRepository;
import es.manti.inmuebles.domain.InmuebleNoEncontradoException;
import es.manti.inmuebles.domain.InmuebleRepository;
import es.manti.inmuebles.domain.InmuebleYaEliminadoException;
import es.manti.inmuebles.domain.MediaDemasiadoGrandeException;
import es.manti.inmuebles.domain.ParametroInvalidoException;
import es.manti.inmuebles.domain.TipoMedia;
import es.manti.inmuebles.domain.TopeMediaAlcanzadoException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

/**
 * Casos de uso de ESCRITURA de la galería multimedia de un inmueble (backoffice
 * ADMIN): alta por ruta, actualización parcial, borrado y subida de archivo.
 *
 * <p>Reglas del issue #18:</p>
 * <ul>
 *   <li>La ruta declarada DEBE empezar por {@code /media/} (se comprueba en el
 *       DTO con {@code @Pattern} y aquí de nuevo, para que la regla de negocio
 *       viva en el dominio y no dependa de la validación del contenedor).</li>
 *   <li>El nombre del archivo NUNCA sale del cliente: se genera
 *       {@code carga-<epoch>-<n>.<ext>} y sólo la extensión (validada) viaja
 *       desde el nombre original — así no hay path traversal ni colisiones.</li>
 *   <li>Sin {@code orden} explícito se usa {@code max(orden) + 1}; el choque de
 *       la UNIQUE {@code (inmueble_id, orden)} sube como 409 desde el advice.</li>
 *   <li>Tamaño tope ({@code manti.media.max-bytes}, 512 MB) y extensiones
 *       admitidas → 413 / 400 respectivamente.</li>
 * </ul>
 *
 * <p>La autorización la aplica el controller ({@code @PreAuthorize}); aquí sólo
 * viven la transaccionalidad y las reglas, igual que en
 * {@link GestionInmuebleService}.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GestionMediaService {

    /** Prefijo público obligatorio de toda ruta de la galería (issue #18). */
    static final String PREFIJO_RUTA_MEDIA = "/media/";

    /**
     * Techo de filas por galería (review PR #125): sin él, un ADMIN podría
     * acumular decenas de miles de filas sobre un inmueble y tumbar el detalle
     * PÚBLICO (un solo GET devolvería un JSON gigante). Cuota alcanzada → 409.
     */
    static final int MAX_POR_INMUEBLE = 100;

    private final InmuebleRepository inmuebles;
    private final InmuebleMediaRepository media;
    private final AlmacenamientoMediaPort almacenamiento;
    private final MediaProperties propiedades;

    /** Alta por ruta ya existente en el directorio de medios. */
    @Transactional
    public InmuebleMedia crear(Long inmuebleId, TipoMedia tipo, String ruta, Short orden, String titulo) {
        inmuebleVigente(inmuebleId);
        if (ruta == null || !ruta.startsWith(PREFIJO_RUTA_MEDIA)) {
            throw new ParametroInvalidoException("ruta", "debe empezar por " + PREFIJO_RUTA_MEDIA);
        }
        // No se puede dar de alta una fila que apunta a un fichero que no está
        // en el directorio de medios (review PR #125).
        if (!almacenamiento.existe(ruta)) {
            throw new ParametroInvalidoException("ruta",
                    "el archivo no existe en el directorio de medios");
        }
        comprobarTope(inmuebleId);
        InmuebleMedia creada = media.guardar(InmuebleMedia.nuevo(
                inmuebleId, tipo, ruta, orden != null ? orden : siguienteOrden(inmuebleId), titulo));
        log.info("Media {} creada para el inmueble {} ({}, orden {})",
                creada.getId(), inmuebleId, creada.getTipo(), creada.getOrden());
        return creada;
    }

    /** PATCH parcial: los campos nulos no se tocan (el contrato no admite resetear a null). */
    @Transactional
    public InmuebleMedia actualizar(Long inmuebleId, Long mediaId, Short orden, String titulo) {
        InmuebleMedia existente = buscarDeInmueble(inmuebleId, mediaId);
        existente.actualizar(orden, titulo);
        InmuebleMedia guardada = media.guardar(existente);
        log.info("Media {} del inmueble {} actualizada (orden {}, titulo {})",
                mediaId, inmuebleId, guardada.getOrden(), tituloSeguro(guardada.getTitulo()));
        return guardada;
    }

    /**
     * Borrado de la fila de la galería. El ARCHIVO se conserva en disco: borrar
     * bytes por una petición administrativa podría destruir fotos del seed o
     * referenciadas por otro medio, y el coste de una huérfana es nulo.
     */
    @Transactional
    public void eliminar(Long inmuebleId, Long mediaId) {
        InmuebleMedia existente = buscarDeInmueble(inmuebleId, mediaId);
        media.eliminar(existente);
        log.info("Media {} del inmueble {} eliminada", mediaId, inmuebleId);
    }

    /** Subida multipart: valida, escribe el archivo con nombre generado y crea la fila. */
    @Transactional
    public InmuebleMedia subir(Long inmuebleId, MultipartFile archivo, String titulo, Short orden) {
        inmuebleVigente(inmuebleId);
        if (archivo == null || archivo.isEmpty()) {
            throw new ParametroInvalidoException("file", "el archivo es obligatorio y no puede estar vacío");
        }
        if (archivo.getSize() > propiedades.maxBytes()) {
            throw new MediaDemasiadoGrandeException(propiedades.maxBytes());
        }
        String extension = extensionDe(archivo.getOriginalFilename());
        if (!TipoMedia.extensionAdmitida(extension)) {
            throw new ParametroInvalidoException("file",
                    "extensión no admitida (admite " + String.join(", ", admitidas()) + ")");
        }
        // El techo se comprueba ANTES de escribir nada en disco.
        comprobarTope(inmuebleId);
        String nombre = nombreGenerado(extension);
        String ruta;
        try (InputStream contenido = archivo.getInputStream()) {
            ruta = almacenamiento.guardar(inmuebleId, nombre, contenido);
        } catch (IOException e) {
            // getInputStream() falla sólo si el cliente/contenedor ya no puede
            // servir el payload: mismo destino que un error de disco.
            throw new AlmacenamientoMediaException(e);
        }
        InmuebleMedia creada;
        try {
            // La entidad es IDENTITY: el INSERT se ejecuta DENTRO de save(), así
            // que una colisión de la UNIQUE (inmueble_id, orden) llega aquí y se
            // puede retirar el archivo recién escrito antes de re-lanzarla
            // (review PR #125) — no queda ningún huérfano en el directorio.
            creada = media.guardar(InmuebleMedia.nuevo(inmuebleId,
                    TipoMedia.desdeExtension(extension), ruta,
                    orden != null ? orden : siguienteOrden(inmuebleId), titulo));
        } catch (DataIntegrityViolationException e) {
            almacenamiento.eliminar(ruta);
            throw e;
        }
        log.info("Archivo {} subido para el inmueble {} ({} bytes, orden {})",
                nombre, inmuebleId, archivo.getSize(), creada.getOrden());
        return creada;
    }

    /**
     * Nombre del archivo NUNCA tomado del cliente: {@code carga-<epoch>-<n>.<ext>}
     * con epoch en milisegundos y un entero aleatorio para que dos subidas en el
     * mismo milisegundo no colisionen.
     */
    static String nombreGenerado(String extension) {
        return String.format(Locale.ROOT, "carga-%d-%d.%s",
                System.currentTimeMillis(), ThreadLocalRandom.current().nextInt(1000, 100_000), extension);
    }

    /**
     * Título tal cual llega del cliente pero LIMPIO para el log: sin CR/LF ni
     * tabuladores, que podrían fabricar líneas falsas en la salida del
     * servidor (review PR #125). El valor persistido no se toca.
     */
    static String tituloSeguro(String titulo) {
        return titulo == null ? null : titulo.replaceAll("[\\r\\n\\t]", " ");
    }

    /** Extensión en minúsculas sin punto; "" si el nombre no la trae. */
    static String extensionDe(String nombre) {
        if (nombre == null || nombre.isBlank()) {
            return "";
        }
        String limpio = nombre.trim().toLowerCase(Locale.ROOT);
        int punto = limpio.lastIndexOf('.');
        if (punto < 0 || punto == limpio.length() - 1) {
            return "";
        }
        String extension = limpio.substring(punto + 1);
        return extension.replaceAll("[^a-z0-9]", "");
    }

    /** Extensiones admitidas con punto, ordenadas, para el mensaje del 400. */
    private static List<String> admitidas() {
        return Stream.concat(TipoMedia.EXTENSIONES_FOTO.stream(), TipoMedia.EXTENSIONES_VIDEO.stream())
                .sorted()
                .map(extension -> "." + extension)
                .toList();
    }

    /** Cuota de la galería: lanza 409 si el inmueble ya está en el techo. */
    private void comprobarTope(Long inmuebleId) {
        int actuales = media.contarPorInmueble(List.of(inmuebleId)).getOrDefault(inmuebleId, 0);
        if (actuales >= MAX_POR_INMUEBLE) {
            throw new TopeMediaAlcanzadoException(inmuebleId, actuales, MAX_POR_INMUEBLE);
        }
    }

    private Short siguienteOrden(Long inmuebleId) {
        return (short) (media.maximoOrden(inmuebleId) + 1);
    }

    private InmuebleMedia buscarDeInmueble(Long inmuebleId, Long mediaId) {
        inmuebleVigente(inmuebleId);
        return media.porInmuebleYId(inmuebleId, mediaId)
                .orElseThrow(() -> new InmuebleMediaNoEncontradaException(inmuebleId, mediaId));
    }

    /** Mismo patrón que el CRUD de inmuebles: 404 si no existe, 409 si está eliminado. */
    private void inmuebleVigente(Long inmuebleId) {
        Inmueble inmueble = inmuebles.porIdIncluyendoEliminados(inmuebleId)
                .orElseThrow(() -> new InmuebleNoEncontradoException(inmuebleId));
        if (inmueble.getEliminadoEn() != null) {
            throw new InmuebleYaEliminadoException(inmuebleId);
        }
    }
}
