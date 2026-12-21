package es.manti.inmuebles.domain;

/**
 * Techo de elementos por galería alcanzado ({@code MAX_POR_INMUEBLE}).
 *
 * <p>Sin límite, un ADMIN (o un script con su token) podría crear decenas de
 * miles de filas sobre un mismo inmueble y tumbar el detalle PÚBLICO con un
 * solo GET. Se responde 409 con un problem type propio, con el mismo patrón
 * que {@link AlertaLimiteExcedidoException} (cuota alcanzada → retry con
 * borrado, no es un error del request).</p>
 */
public class TopeMediaAlcanzadoException extends RuntimeException {

    public TopeMediaAlcanzadoException(Long inmuebleId, int total, int maximo) {
        super("El inmueble " + inmuebleId + " ya tiene " + total
                + " elementos en su galería (máximo " + maximo + ")");
    }
}
