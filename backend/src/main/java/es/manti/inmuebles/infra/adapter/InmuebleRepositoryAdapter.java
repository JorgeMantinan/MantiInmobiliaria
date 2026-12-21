package es.manti.inmuebles.infra.adapter;

import es.manti.inmuebles.domain.EstadoInmueble;
import es.manti.inmuebles.domain.Inmueble;
import es.manti.inmuebles.domain.InmuebleAdminResumen;
import es.manti.inmuebles.domain.InmuebleCursor;
import es.manti.inmuebles.domain.InmuebleFiltros;
import es.manti.inmuebles.domain.InmuebleOrden;
import es.manti.inmuebles.domain.InmuebleRepository;
import es.manti.inmuebles.domain.InmuebleResumen;
import es.manti.inmuebles.domain.TipoInmueble;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Adaptador JPA del puerto {@link InmuebleRepository}. Ramifica entre la query
 * "sin cursor" (primera página: la B-tree entrega filas ya ordenadas) y la
 * "con cursor" (keyset con Index Cond); ver el javadoc de
 * {@link InmuebleJpaRepository} por qué son métodos distintos.
 *
 * <p>Es AQUÍ donde el municipio crudo del puerto se convierte en patrón LIKE
 * (comodines, escape {@code !} y minúsculas, {@link PatronMunicipio#de}):
 * el escape es sintaxis SQL y no debe colarse en application/domain
 * (issue #20).</p>
 */
@Repository
@RequiredArgsConstructor
public class InmuebleRepositoryAdapter implements InmuebleRepository {

    private final InmuebleJpaRepository jpaRepository;

    @Override
    public List<InmuebleResumen> listar(InmuebleFiltros filtros, InmuebleOrden orden,
                                        InmuebleCursor cursor, int limite) {
        // page 0 + límite: el keyset va DENTRO de la query (predicado de cursor),
        // la Pageable sólo aporta el LIMIT — jamás un OFFSET profundo.
        Pageable pagina = PageRequest.of(0, limite);
        EstadoInmueble estado = filtros.estado();
        TipoInmueble tipo = filtros.tipo();
        String municipioPatron = PatronMunicipio.de(filtros.municipio());
        BigDecimal precioMin = filtros.precioMin();
        BigDecimal precioMax = filtros.precioMax();
        Short habitacionesMin = filtros.habitacionesMin();
        Boolean destacado = filtros.destacado();

        if (cursor == null) {
            return switch (orden) {
                case CREADO_DESC -> jpaRepository.listarPorCreadoDesc(
                        estado, tipo, municipioPatron, precioMin, precioMax, habitacionesMin,
                        destacado, pagina);
                case CREADO_ASC -> jpaRepository.listarPorCreadoAsc(
                        estado, tipo, municipioPatron, precioMin, precioMax, habitacionesMin,
                        destacado, pagina);
                case PRECIO_ASC -> jpaRepository.listarPorPrecioAsc(
                        estado, tipo, municipioPatron, precioMin, precioMax, habitacionesMin,
                        destacado, pagina);
                case PRECIO_DESC -> jpaRepository.listarPorPrecioDesc(
                        estado, tipo, municipioPatron, precioMin, precioMax, habitacionesMin,
                        destacado, pagina);
            };
        }
        return switch (orden) {
            case CREADO_DESC -> jpaRepository.listarPorCreadoDescConCursor(
                    estado, tipo, municipioPatron, precioMin, precioMax, habitacionesMin, destacado,
                    cursor.creadoEn(), cursor.id(), pagina);
            case CREADO_ASC -> jpaRepository.listarPorCreadoAscConCursor(
                    estado, tipo, municipioPatron, precioMin, precioMax, habitacionesMin, destacado,
                    cursor.creadoEn(), cursor.id(), pagina);
            case PRECIO_ASC -> jpaRepository.listarPorPrecioAscConCursor(
                    estado, tipo, municipioPatron, precioMin, precioMax, habitacionesMin, destacado,
                    cursor.precio(), cursor.id(), pagina);
            case PRECIO_DESC -> jpaRepository.listarPorPrecioDescConCursor(
                    estado, tipo, municipioPatron, precioMin, precioMax, habitacionesMin, destacado,
                    cursor.precio(), cursor.id(), pagina);
        };
    }

    @Override
    public long contar(InmuebleFiltros filtros) {
        return jpaRepository.contar(
                filtros.estado(), filtros.tipo(), PatronMunicipio.de(filtros.municipio()),
                filtros.precioMin(), filtros.precioMax(), filtros.habitacionesMin(), filtros.destacado());
    }

    @Override
    public List<InmuebleAdminResumen> listarAdmin(InmuebleFiltros filtros, boolean incluyeEliminados,
                                                  int pagina, int tamano) {
        // OFFSET sólo aquí (listado admin): el feed público nunca lo usa.
        Pageable paginaOffset = PageRequest.of(pagina, tamano);
        return jpaRepository.listarAdmin(
                filtros.estado(), filtros.tipo(), PatronMunicipio.de(filtros.municipio()),
                filtros.precioMin(), filtros.precioMax(), filtros.habitacionesMin(),
                filtros.destacado(), incluyeEliminados, paginaOffset);
    }

    @Override
    public long contarAdmin(InmuebleFiltros filtros, boolean incluyeEliminados) {
        return jpaRepository.contarAdmin(
                filtros.estado(), filtros.tipo(), PatronMunicipio.de(filtros.municipio()),
                filtros.precioMin(), filtros.precioMax(), filtros.habitacionesMin(),
                filtros.destacado(), incluyeEliminados);
    }

    @Override
    public List<InmuebleResumen> listarNuevosDesde(InmuebleFiltros filtros, Long desdeId, int limite) {
        // Mismo patrón que listar(): page 0 + límite, el rango va DENTRO de la
        // query y la Pageable sólo aporta el LIMIT (jamás un OFFSET).
        return jpaRepository.listarNuevosDesde(
                filtros.estado(), filtros.tipo(), PatronMunicipio.de(filtros.municipio()),
                filtros.precioMin(), filtros.precioMax(), filtros.habitacionesMin(),
                filtros.destacado(), desdeId, PageRequest.of(0, limite));
    }

    @Override
    public long maximoId() {
        return jpaRepository.maximoId();
    }

    @Override
    public Optional<Inmueble> porId(Long id) {
        return jpaRepository.findByIdAndEliminadoEnIsNull(id);
    }

    @Override
    public Optional<Inmueble> porIdIncluyendoEliminados(Long id) {
        return jpaRepository.findById(id);
    }

    @Override
    public Inmueble guardar(Inmueble inmueble) {
        return jpaRepository.save(inmueble);
    }
}
