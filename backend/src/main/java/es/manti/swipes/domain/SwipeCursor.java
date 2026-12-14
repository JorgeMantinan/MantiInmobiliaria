package es.manti.swipes.domain;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

/**
 * Cursor opaco de la paginación keyset (nunca offset en deck ni favoritos).
 *
 * <p>Formato: {@code Base64url(ÁMBITO|valor|id|pagina)} donde {@code valor} es el
 * instante ISO-8601 de la clave de orden y {@code id} el desempate; {@code pagina}
 * es el índice (0-based) de la página que traerá este cursor, que el envelope
 * {@code CursorPage.page} devuelve al cliente (issue #19). El ámbito viaja
 * DENTRO del cursor para rechazar con 400 un cursor emitido para el otro
 * listado (mismo patrón que el campo {@code ORDEN} de
 * {@code es.manti.inmuebles.domain.InmuebleCursor}): sin esa marca, un cursor
 * de deck usado en favoritos devolvería páginas corruptas en vez de un error.</p>
 *
 * <p>Los cursors emitidos antes de la issue #19 (sin segmento {@code pagina})
 * se rechazan con 400: el formato del cursor es opaco y el contrato de la API
 * aún no estaba congelado.</p>
 *
 * <p>El segmento {@code pagina} es SÓLO INFORMATIVO para el envelope: viaja en
 * base64url sin firmar y el predicado keyset se construye únicamente con
 * {@code valor|id} (más el ámbito, que también se valida al decodificar) —
 * manipularlo sólo cambiaría el número de página que se reporta al cliente,
 * nunca las filas devueltas.</p>
 *
 * @param ambito   listado que emitió el cursor (de coincidir con el actual)
 * @param creadoEn clave temporal: {@code created_at} del inmueble (deck) o
 *                 {@code creado_en} del swipe (favoritos)
 * @param id       desempate: id del inmueble (deck) o id del swipe (favoritos)
 * @param pagina   índice de la página que traerá este cursor (>= 1)
 */
public record SwipeCursor(Ambito ambito, Instant creadoEn, Long id, int pagina) {

    private static final String SEPARADOR = "|";

    /** Listado que genera el cursor; cada uno con su propia clave de orden. */
    public enum Ambito {
        /** Inmuebles activos aún no swipeados: keyset sobre {@code inmuebles(created_at, id)}. */
        DECK,
        /** Favoritos del usuario: keyset sobre {@code swipes(creado_en, id)}. */
        FAVORITOS
    }

    public String codificar() {
        String bruto = String.join(SEPARADOR, ambito.name(), creadoEn.toString(),
                String.valueOf(id), String.valueOf(pagina));
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(bruto.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Decodifica y valida un cursor recibido por query param.
     *
     * @param base64      cursor opaco del cliente
     * @param ambitoActual listado pedido en ESTA petición
     * @throws CursorInvalidoException si no es base64, no tiene el formato (los
     *                                 cursors previos a la issue #19 sólo tienen
     *                                 3 segmentos), el instante o el id no son
     *                                 parseables, o el ámbito no coincide con el
     *                                 pedido
     */
    public static SwipeCursor decodificar(String base64, Ambito ambitoActual) {
        String bruto;
        try {
            bruto = new String(Base64.getUrlDecoder().decode(base64), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new CursorInvalidoException();
        }
        String[] partes = bruto.split("\\" + SEPARADOR, -1);
        if (partes.length != 4) {
            throw new CursorInvalidoException();
        }
        Ambito ambito;
        try {
            ambito = Ambito.valueOf(partes[0]);
        } catch (IllegalArgumentException e) {
            throw new CursorInvalidoException();
        }
        if (ambito != ambitoActual) {
            throw new CursorInvalidoException();
        }
        try {
            Instant creadoEn = Instant.parse(partes[1]);
            Long id = Long.valueOf(partes[2]);
            int pagina = Integer.parseInt(partes[3]);
            if (id <= 0 || pagina < 1) {
                throw new CursorInvalidoException();
            }
            return new SwipeCursor(ambito, creadoEn, id, pagina);
        } catch (NumberFormatException | java.time.format.DateTimeParseException e) {
            throw new CursorInvalidoException();
        }
    }
}
