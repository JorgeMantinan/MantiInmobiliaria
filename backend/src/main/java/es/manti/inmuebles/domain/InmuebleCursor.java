package es.manti.inmuebles.domain;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

/**
 * Cursor opaco de la paginación keyset (NUNCA offset en el feed público).
 *
 * <p>Formato: {@code Base64url(ORDEN|valor|id|pagina)} donde {@code valor} es el
 * {@code created_at} ISO-8601 en el orden por defecto o el precio en los órdenes
 * por precio; {@code id} es el tie-break para valores repetidos; {@code pagina}
 * es el índice (0-based) de la página que este cursor va a traer, que el
 * envelope {@code CursorPage.page} devuelve al cliente (issue #19). El campo
 * {@code ORDEN} viaja dentro del cursor para detectar cursors emitidos con otro
 * {@code sort} (se rechazan con 400 en vez de devolver páginas inconsistentes).</p>
 *
 * <p>Los cursors emitidos antes de la issue #19 (sin segmento {@code pagina})
 * se rechazan con 400: el formato del cursor es opaco y el contrato de la API
 * aún no estaba congelado.</p>
 *
 * <p>El segmento {@code pagina} es SÓLO INFORMATIVO para el envelope: viaja en
 * base64url sin firmar y el predicado keyset se construye únicamente con
 * {@code valor|id}, que sí se validan al decodificar — manipularlo sólo
 * cambiaría el número de página que se reporta al cliente, nunca las filas
 * devueltas.</p>
 *
 * @param orden   orden con el que se emitió el cursor (de coincidir con el actual)
 * @param creadoEn created_at del último elemento de la página (sólo CREADO_DESC)
 * @param precio  precio del último elemento de la página (sólo órdenes por precio)
 * @param id      id del último elemento de la página (tie-break)
 * @param pagina  índice de la página que traerá este cursor (>= 1)
 */
public record InmuebleCursor(InmuebleOrden orden, Instant creadoEn, BigDecimal precio,
                             Long id, int pagina) {

    private static final String SEPARADOR = "|";

    public String codificar() {
        String valor = orden.porPrecio() ? precio.toPlainString() : creadoEn.toString();
        String bruto = String.join(SEPARADOR, orden.name(), valor,
                String.valueOf(id), String.valueOf(pagina));
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(bruto.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Decodifica y valida un cursor recibido por query param.
     *
     * @param base64       cursor opaco del cliente
     * @param ordenActual  orden pedido en ESTA petición
     * @throws CursorInvalidoException si no es base64, no tiene el formato (los
     *                                 cursors previos a la issue #19 sólo tienen
     *                                 3 segmentos) o el orden no coincide con el
     *                                 pedido
     */
    public static InmuebleCursor decodificar(String base64, InmuebleOrden ordenActual) {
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
        InmuebleOrden orden;
        try {
            orden = InmuebleOrden.valueOf(partes[0]);
        } catch (IllegalArgumentException e) {
            throw new CursorInvalidoException();
        }
        if (orden != ordenActual) {
            throw new CursorInvalidoException();
        }
        try {
            Instant creadoEn = orden.porPrecio() ? null : Instant.parse(partes[1]);
            BigDecimal precio = orden.porPrecio() ? new BigDecimal(partes[1]) : null;
            Long id = Long.valueOf(partes[2]);
            int pagina = Integer.parseInt(partes[3]);
            if (id <= 0 || pagina < 1) {
                throw new CursorInvalidoException();
            }
            return new InmuebleCursor(orden, creadoEn, precio, id, pagina);
        } catch (NumberFormatException | java.time.format.DateTimeParseException e) {
            throw new CursorInvalidoException();
        }
    }
}
