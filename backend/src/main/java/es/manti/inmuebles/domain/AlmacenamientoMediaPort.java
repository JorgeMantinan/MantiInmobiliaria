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

    /**
     * ¿Existe YA un archivo en el directorio de medios para esa ruta pública?
     * Lo usa el alta por ruta: no se puede crear una fila que apunta a un
     * fichero que no está en disco (review PR #125).
     *
     * @param ruta ruta pública {@code /media/...}
     * @return true sólo si es una ruta del directorio y el fichero existe
     */
    boolean existe(String ruta);

    /**
     * Borra el archivo al que apunta esa ruta pública (best-effort). Sólo se
     * invoca para deshacer una subida cuyo INSERT posterior ha fallado: si el
     * borrado también falla se ignora, porque lo importante es re-lanzar el
     * error original.
     *
     * @param ruta ruta pública {@code /media/...}
     */
    void eliminar(String ruta);
}
