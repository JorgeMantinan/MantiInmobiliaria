package es.manti.inmuebles.application;

import es.manti.inmuebles.domain.Inmueble;
import es.manti.inmuebles.domain.InmuebleMedia;

import java.util.List;

/**
 * Detalle de un inmueble junto a su galería: la ficha pública necesita las DOS
 * piezas y el servicio de búsqueda es el que las carga (dos queries, sin N+1).
 *
 * @param inmueble anuncio vigente (404 si no existe o está eliminado)
 * @param media    galería ordenada por {@code orden}; vacía si no hay
 */
public record DetalleInmueble(Inmueble inmueble, List<InmuebleMedia> media) {
}
