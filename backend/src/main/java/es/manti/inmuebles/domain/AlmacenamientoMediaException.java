package es.manti.inmuebles.domain;

/**
 * No se pudo crear o escribir el archivo en el directorio de medios
 * ({@code manti.media.directorio}): 500 con un mensaje claro y SIN volcar la
 * ruta interna ni el stacktrace (el detalle real va al log).
 */
public class AlmacenamientoMediaException extends RuntimeException {

    public AlmacenamientoMediaException() {
        super("No se pudo guardar el archivo en el directorio de medios "
                + "(manti.media.directorio): compruebe permisos y espacio en disco");
    }

    public AlmacenamientoMediaException(Throwable causa) {
        this();
        initCause(causa);
    }
}
