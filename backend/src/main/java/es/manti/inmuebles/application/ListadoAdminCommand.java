package es.manti.inmuebles.application;

import es.manti.inmuebles.domain.EstadoInmueble;

/**
 * Entrada del listado del backoffice (issues #21 y #79). Los valores crudos de
 * la query string se validan en el servicio (tamaño de página y municipio en la
 * capa api): la capa application no conoce tipos de la capa api.
 *
 * @param incluyeEliminados {@code true} ⇒ incluye también los inmuebles con
 *                          soft-delete (auditoría de borrados)
 * @param page              índice de página, 0-based (se acota a 0..10.000)
 * @param size              filas por página (se acota a 1..100)
 */
public record ListadoAdminCommand(
        EstadoInmueble estado,
        String municipio,
        Boolean destacado,
        boolean incluyeEliminados,
        int page,
        int size) {
}
