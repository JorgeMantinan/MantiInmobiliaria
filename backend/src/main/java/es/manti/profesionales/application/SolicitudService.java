package es.manti.profesionales.application;

import es.manti.profesionales.domain.ClaveIdempotenciaConflictivaException;
import es.manti.profesionales.domain.Gremio;
import es.manti.profesionales.domain.Solicitud;
import es.manti.profesionales.domain.SolicitudIdempotencia;
import es.manti.profesionales.domain.SolicitudIdempotenciaRepository;
import es.manti.profesionales.domain.SolicitudRepository;
import es.manti.shared.log.Pii;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Casos de uso del ciclo de vida de una solicitud de servicio.
 *
 * <p>El alta es UNA sola transacción: se guarda la solicitud con sus gremios,
 * se encolan las filas del outbox de notificaciones
 * ({@link NotificacionOutboxService}) y — si el cliente envía
 * {@code Idempotency-Key} — se registra la clave gastada, siguiendo el patrón
 * transaccional outbox de la skill {@code microservicios} y la regla de
 * idempotencia de la skill {@code api-rest} #9. Si la transacción hace
 * rollback, tampoco quedan notificaciones ni claves "fantasma".</p>
 *
 * <p>La carrera de dos envíos simultáneos con la MISMA clave se resuelve con un
 * retry único en transacción NUEVA (mismo patrón que {@code SwipeService}): el
 * segundo INSERT de la clave espera al commit del primero y sale con
 * {@link DataIntegrityViolationException}, así que se relee la clave —ya
 * visible— y se hace replay de la respuesta original. Ver {@link #crear}.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SolicitudService {

    /** Código HTTP que se guarda como respuesta original del alta (201 Created). */
    static final int CODIGO_ALTA = 201;

    /** Tamaño de página del listado admin: se acota a 1..100 (skill api-rest). */
    static final int TAMANO_MAXIMO = 100;

    /** Índice máximo de página del listado admin: corta OFFSET profundos (issue #150). */
    static final int PAGINA_MAXIMA = 10_000;

    private final SolicitudRepository solicitudes;
    private final GremioService gremios;
    private final NotificacionOutboxService outbox;
    private final SolicitudIdempotenciaRepository idempotencia;

    /**
     * Cada intento de {@link #crear} corre en SU propia transacción: PostgreSQL
     * aborta la transacción en la que salta la violación de la UNIQUE, así que
     * la relectura dentro de esa misma transacción fallaría con «current
     * transaction is aborted» en vez de devolver la fila ganadora.
     */
    private final TransactionTemplate transaccion;

    /**
     * Alta de una solicitud pública (anónima, con rate limit por IP).
     *
     * @param comando          datos de la solicitud
     * @param claveIdempotencia cabecera {@code Idempotency-Key} opcional
     *                          ({@code null} o en blanco = sin idempotencia)
     * @param ipOrigen         IP del solicitante: se guarda en el outbox como
     *                         clave del techo por origen de notificaciones
     *                         (issue #143); {@code null} si no se conoce
     * @return la solicitud creada (o la original, en replay) y el código HTTP
     * @throws es.manti.profesionales.domain.GremioInexistenteException 400 si
     *         algún gremio pedido no existe
     * @throws ClaveIdempotenciaConflictivaException 409 si la clave ya se usó
     *         con un cuerpo distinto
     * @throws DataIntegrityViolationException 409 si el conflicto no es el de
     *         la clave (no era una carrera de idempotencia)
     */
    public AltaSolicitud crear(NuevaSolicitudCommand comando, String claveIdempotencia,
                               String ipOrigen) {
        if (claveIdempotencia == null || claveIdempotencia.isBlank()) {
            return new AltaSolicitud(transaccion.execute(estado -> alta(comando, ipOrigen)),
                    CODIGO_ALTA);
        }
        try {
            return transaccion.execute(
                    estado -> crearConClave(comando, claveIdempotencia, ipOrigen));
        } catch (DataIntegrityViolationException choque) {
            return transaccion.execute(estado -> resolverCarrera(choque, comando, claveIdempotencia));
        }
    }

    /** Primer intento con clave: replay si ya existe; si no, alta + clave en la MISMA transacción. */
    private AltaSolicitud crearConClave(NuevaSolicitudCommand comando, String clave,
                                        String ipOrigen) {
        Optional<SolicitudIdempotencia> registro = idempotencia.porClave(clave);
        if (registro.isPresent()) {
            return reenviar(comando, clave, registro.get());
        }
        Solicitud solicitud = alta(comando, ipOrigen);
        // Misma transacción: la clave sólo queda gastada si la solicitud se guarda.
        idempotencia.guardar(
                new SolicitudIdempotencia(clave, solicitud.getId(), CODIGO_ALTA));
        log.debug("Clave de idempotencia {} asociada a la solicitud {}",
                clave, solicitud.getId());
        return new AltaSolicitud(solicitud, CODIGO_ALTA);
    }

    /**
     * Retry único tras chocar con la UNIQUE de la clave: la transacción anterior
     * hizo rollback (no queda solicitud ni outbox huérfanos) y aquí se relee la
     * clave en una transacción NUEVA para devolver la respuesta ORIGINAL. Si la
     * clave sigue sin estar, el choque no era el de la idempotencia y se
     * relanza (409 genérico de integridad).
     */
    private AltaSolicitud resolverCarrera(DataIntegrityViolationException choque,
                                          NuevaSolicitudCommand comando, String clave) {
        Optional<SolicitudIdempotencia> registro = idempotencia.porClave(clave);
        if (registro.isEmpty()) {
            throw choque;
        }
        log.debug("Carrera de idempotencia resuelta con relectura: clave {}", clave);
        return reenviar(comando, clave, registro.get());
    }

    /** Crea la solicitud y encola su outbox en la MISMA transacción. */
    private Solicitud alta(NuevaSolicitudCommand comando, String ipOrigen) {
        List<Gremio> pedidos = gremios.resolver(comando.gremios());
        Solicitud solicitud = solicitudes.guardar(Solicitud.nueva(
                comando.nombreContacto(), comando.emailContacto(), comando.telefono(),
                comando.municipio(), comando.descripcion(), pedidos));
        // Misma transacción: sin commit no hay filas de notificación.
        outbox.encolarParaSolicitud(solicitud, ipOrigen);
        // El municipio es PII del solicitante (issue #45): se loguea sólo con
        // prefijo, para poder diagnosticar sin dejar el dato completo.
        log.info("Solicitud {} creada en {} ({} gremio(s))",
                solicitud.getId(), Pii.mascararTexto(solicitud.getMunicipio()), pedidos.size());
        return solicitud;
    }

    /**
     * Replay de una clave ya gastada: devuelve la respuesta ORIGINAL (mismo id,
     * mismo código). Si el cuerpo de la petición no describe la misma operación,
     * se responde 409 en lugar de reutilizar un resultado ajeno.
     */
    private AltaSolicitud reenviar(NuevaSolicitudCommand comando, String clave,
                                   SolicitudIdempotencia registro) {
        Solicitud original = solicitudes.porId(registro.getSolicitudId())
                .orElseThrow(() -> ClaveIdempotenciaConflictivaException.sinSolicitud(clave));
        if (!mismoContenido(comando, original)) {
            throw ClaveIdempotenciaConflictivaException.cuerpoDistinto(clave);
        }
        log.debug("Replay de la clave {}: solicitud {} (código {})",
                clave, original.getId(), registro.getCodigo());
        return new AltaSolicitud(original, registro.getCodigo());
    }

    /**
     * ¿Describe la petición la MISMA operación que la original? Los gremios se
     * comparan como CONJUNTO normalizado (el orden no forma parte del pedido y
     * la entidad los guarda en un {@code Set}); el resto de campos, tal cual.
     */
    private static boolean mismoContenido(NuevaSolicitudCommand comando, Solicitud original) {
        return Objects.equals(comando.nombreContacto(), original.getNombreContacto())
                && Objects.equals(comando.emailContacto(), original.getEmailContacto())
                && Objects.equals(comando.telefono(), original.getTelefono())
                && Objects.equals(comando.municipio(), original.getMunicipio())
                && Objects.equals(comando.descripcion(), original.getDescripcion())
                && gremiosNormalizados(comando.gremios())
                       .equals(gremiosNormalizados(original.getGremios()));
    }

    private static Set<String> gremiosNormalizados(List<String> slugs) {
        Set<String> normalizados = new HashSet<>();
        if (slugs != null) {
            slugs.forEach(slug -> normalizados.add(Gremio.normalizarSlug(slug)));
        }
        return normalizados;
    }

    private static Set<String> gremiosNormalizados(Set<Gremio> pedidos) {
        Set<String> normalizados = new HashSet<>();
        pedidos.forEach(gremio -> normalizados.add(Gremio.normalizarSlug(gremio.getSlug())));
        return normalizados;
    }

    /**
     * Página del listado del backoffice (OFFSET, más recientes primero), ya
     * con los totales para el envelope {@code CursorPage} (issue #150). Los
     * gremios se resuelven en UNA sola query.
     *
     * @param page índice 0-based (el servicio lo acota a 0..10.000)
     * @param size tamaño de página (el servicio lo acota a 1..100)
     */
    @Transactional(readOnly = true)
    public ListadoAdminSolicitudes listar(int page, int size) {
        int pagina = Math.clamp(page, 0, PAGINA_MAXIMA);
        int tamano = Math.clamp(size, 1, TAMANO_MAXIMO);
        List<Solicitud> filas = solicitudes.pagina(pagina, tamano);
        long total = solicitudes.contar();
        Long totalPaginas = (total + tamano - 1) / tamano;
        if (filas.isEmpty()) {
            return new ListadoAdminSolicitudes(List.of(), pagina, total, totalPaginas);
        }
        Map<Long, List<String>> gremiosPedidos = solicitudes.slugsDeGremios(
                filas.stream().map(Solicitud::getId).toList());
        List<SolicitudResumen> resumenes = filas.stream()
                .map(fila -> new SolicitudResumen(
                        fila.getId(), fila.getNombreContacto(), fila.getEmailContacto(),
                        fila.getTelefono(), fila.getMunicipio(), fila.getDescripcion(),
                        fila.getEstado(), gremiosPedidos.getOrDefault(fila.getId(), List.of()),
                        fila.getCreadoEn()))
                .toList();
        log.debug("Listado admin de solicitudes: página {} con {} filas (total {})",
                pagina, resumenes.size(), total);
        return new ListadoAdminSolicitudes(resumenes, pagina, total, totalPaginas);
    }
}
