package es.manti.profesionales.domain;

/**
 * Envíos del outbox en la ventana del techo POR ORIGEN, para UNA IP
 * (issue #143): una fila del {@code GROUP BY origen_ip}.
 *
 * <p><b>Proyección multi-fila, nunca un {@code Map} en la query</b> (issue
 * #172): Spring Data sólo admite {@code Map} como tipo de retorno cuando la
 * query devuelve EXACTAMENTE UNA fila; con 2+ IPs distintas en la ventana de
 * 1 h lanzaba {@code IncorrectResultSizeDataAccessException} y reventaba la
 * pasada del despachador. El JPA devuelve {@code List<OrigenConteo>}
 * (constructor expression, patrón de {@code ConteoMedia} de inmuebles) y el
 * adaptador lo traduce al {@code Map} que consume la aplicación.</p>
 *
 * @param origen IP de origen (nunca nula: el filtro la excluye)
 * @param conteo nº de envíos de esa IP en la ventana
 */
public record OrigenConteo(String origen, Long conteo) {
}
