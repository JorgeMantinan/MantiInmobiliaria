package es.manti.inmuebles.domain;

import java.io.InputStream;

/**
 * Puerto de almacenamiento en disco de los archivos de la galería (adaptador
 * en infra): el dominio decide QUÉ se guarda y con qué nombre, pero no sabe
 * dónde está el directorio de medios ni cómo se escribe en él.
 */
public interface AlmacenamientoMediaPort {

    /**
     * Guarda el contenido en {@code <directorio>/inmuebles/<inmuebleId>/<nombre>}
     * (creando la carpeta si no existe) y devuelve la ruta PÚBLICA
     * {@code /media/inmuebles/<inmuebleId>/<nombre>}, que es la que viaja en la
     * API y la que sirve el frontend.
     *
     * @param inmuebleId dueño del archivo (define la subcarpeta)
     * @param nombre     nombre generado por el backend (nunca el del cliente)
     * @param contenido  stream del archivo; se cierra en el adaptador
     * @return ruta pública {@code /media/...}
     * @throws AlmacenamientoMediaException si el directorio no se puede crear o escribir
     */
    String guardar(Long inmuebleId, String nombre, InputStream contenido);
}
