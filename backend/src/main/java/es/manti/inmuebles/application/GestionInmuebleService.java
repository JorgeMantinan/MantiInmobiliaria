package es.manti.inmuebles.application;

import es.manti.inmuebles.domain.Inmueble;
import es.manti.inmuebles.domain.InmuebleAdminResumen;
import es.manti.inmuebles.domain.InmuebleDatos;
import es.manti.inmuebles.domain.InmuebleFiltros;
import es.manti.inmuebles.domain.InmuebleMediaRepository;
import es.manti.inmuebles.domain.InmuebleNoEncontradoException;
import es.manti.inmuebles.domain.InmuebleRepository;
import es.manti.inmuebles.domain.InmuebleYaEliminadoException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Casos de uso de GESTIÓN de inmuebles (backoffice ADMIN): alta, actualización
 * total, borrado lógico y listado administrativo con auditoría de borrados
 * (issues #21 y #79). La autorización la aplica el controller
 * ({@code @PreAuthorize}); aquí sólo vive la transaccionalidad y las reglas.
 *
 * <p>El listado admin vive AQUÍ —y no en {@link BusquedaInmuebleService}—
 * porque es una herramienta de gestión del backoffice, no una lectura del
 * portal: comparte la audiencia ADMIN, el filtro de borrados y el mismo ciclo
 * de vida (alta/edición/borrado) que el resto de métodos de este servicio,
 * mientras que {@code BusquedaInmuebleService} es exclusivamente la lectura
 * PÚBLICA (caché de conteos y cabeceras de caché incluidas). Extraerlo a un
 * servicio de un solo método sólo añadiría una clase más con las mismas tres
 * dependencias.</p>
 *
 * <p>El lookup de escritura NO filtra {@code eliminado_en} para poder separar el
 * 404 (no existe) del 409 (ya eliminado); la API pública sigue usando
 * {@link es.manti.inmuebles.domain.InmuebleRepository#porId(Long)}, que sí filtra
 * y devuelve 404 indistinguible.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GestionInmuebleService {

    /** Tamaño de página del listado admin: se acota a 1..100 (skill api-rest). */
    static final int TAMANO_MAXIMO = 100;

    /** Índice máximo de página del listado admin: corta OFFSET profundos (issue #155). */
    static final int PAGINA_MAXIMA = 10_000;

    private final InmuebleRepository repository;
    private final InmuebleMediaRepository media;
    private final ConteoInmueblesCache conteoCache;

    /**
     * Página del listado del backoffice (OFFSET, orden {@code created_at DESC}).
     * Sólo lo usa el rol ADMIN: con {@code incluyeEliminados} se auditan los
     * borrados lógicos que la API pública nunca devuelve.
     *
     * @param comando filtros + {@code incluyeEliminados} + página/tamaño
     *                (el servicio acota {@code page 0..10.000} y {@code size 1..100})
     */
    @Transactional(readOnly = true)
    public ListadoAdminInmuebles listar(ListadoAdminCommand comando) {
        int pagina = Math.clamp(comando.page(), 0, PAGINA_MAXIMA);
        int tamano = Math.clamp(comando.size(), 1, TAMANO_MAXIMO);
        InmuebleFiltros filtros = new InmuebleFiltros(
                comando.estado(), null, comando.municipio(),
                null, null, null, comando.destacado());

        List<InmuebleAdminResumen> filas = repository.listarAdmin(
                filtros, comando.incluyeEliminados(), pagina, tamano);
        long total = repository.contarAdmin(filtros, comando.incluyeEliminados());
        List<Long> ids = filas.stream().map(InmuebleAdminResumen::id).toList();
        Map<Long, Integer> fotos = ids.isEmpty() ? Map.of() : media.contarPorInmueble(ids);
        Long totalPaginas = (total + tamano - 1) / tamano;
        log.debug("Listado admin: página {} con {} filas (total {}, incluyeEliminados={})",
                pagina, filas.size(), total, comando.incluyeEliminados());
        return new ListadoAdminInmuebles(filas, pagina, total, totalPaginas, fotos);
    }

    @Transactional
    public Inmueble crear(InmuebleDatos datos) {
        Inmueble inmueble = repository.guardar(Inmueble.nuevo(datos));
        conteoCache.invalidarTrasCommit();
        log.info("Inmueble {} creado ({}, {})", inmueble.getId(), inmueble.getTitulo(), inmueble.getEstado());
        return inmueble;
    }

    @Transactional
    public Inmueble actualizar(Long id, InmuebleDatos datos) {
        Inmueble inmueble = buscarParaEscritura(id);
        inmueble.actualizar(datos);
        Inmueble guardado = repository.guardar(inmueble);
        conteoCache.invalidarTrasCommit();
        log.info("Inmueble {} actualizado", id);
        return guardado;
    }

    /** Borrado lógico: marca `eliminado_en` y desaparece de la API pública. */
    @Transactional
    public void eliminar(Long id) {
        Inmueble inmueble = buscarParaEscritura(id);
        inmueble.eliminar();
        repository.guardar(inmueble);
        conteoCache.invalidarTrasCommit();
        log.info("Inmueble {} eliminado (soft-delete)", id);
    }

    /** 404 si no existe; 409 si ya estaba eliminado (no se reescribe un borrado). */
    private Inmueble buscarParaEscritura(Long id) {
        Inmueble inmueble = repository.porIdIncluyendoEliminados(id)
                .orElseThrow(() -> new InmuebleNoEncontradoException(id));
        if (inmueble.getEliminadoEn() != null) {
            throw new InmuebleYaEliminadoException(id);
        }
        return inmueble;
    }
}
