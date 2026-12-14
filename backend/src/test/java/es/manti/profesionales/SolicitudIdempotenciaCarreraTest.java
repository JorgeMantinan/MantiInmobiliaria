package es.manti.profesionales;

import es.manti.profesionales.application.AltaSolicitud;
import es.manti.profesionales.application.NuevaSolicitudCommand;
import es.manti.profesionales.application.SolicitudService;
import es.manti.profesionales.domain.SolicitudIdempotencia;
import es.manti.profesionales.domain.SolicitudIdempotenciaRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

/**
 * Carrera de dos envíos simultáneos con la MISMA {@code Idempotency-Key}
 * (issue #48): el INSERT de la clave choca con la PK y, sin más, la API
 * respondía un 409 genérico de integridad en vez del replay de la respuesta
 * original.
 *
 * <p>La carrera se simula de forma DETERMINISTA con el mismo patrón que
 * {@code RegistroConflictivoTest} y {@code AdminProfesionalConcurrenciaTest}:
 * un spy del repositorio que, en la PRIMERA lectura, devuelve vacío (la otra
 * petición «todavía no ha commiteado») dejando en BD la fila GANADORA ya
 * insertada. El servicio entonces intenta escribir su propia clave y la PK
 * choca de verdad.</p>
 */
@SpringBootTest
@ActiveProfiles("test")
class SolicitudIdempotenciaCarreraTest {

    @Autowired
    private SolicitudService service;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private SolicitudIdempotenciaRepository idempotencia;

    private final String clave = "idem-carrera-" + UUID.randomUUID();

    @AfterEach
    void limpiarFixtures() {
        FixturesProfesionales.limpiar(jdbc);
    }

    @Test
    void crear_conLaMismaClaveSimultanea_devuelveElReplayYNoDejaHuerfanos() {
        String email = "it-carrera-" + UUID.randomUUID() + "@example.com";
        long ganadora = FixturesProfesionales.solicitud(jdbc, email, "fontanero");
        jdbc.update(
                "INSERT INTO solicitudes_idempotencia (clave, solicitud_id, codigo) VALUES (?, ?, 201)",
                clave, ganadora);

        // La primera lectura sale vacía: la otra petición commitea DESPUÉS.
        AtomicBoolean primeraLectura = new AtomicBoolean(true);
        doAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Optional<SolicitudIdempotencia> leida =
                    (Optional<SolicitudIdempotencia>) invocation.callRealMethod();
            return primeraLectura.getAndSet(false) ? Optional.empty() : leida;
        }).when(idempotencia).porClave(clave);

        AltaSolicitud alta = service.crear(comando(email), clave);

        // Replay exacto: la ORIGINAL, con el código original (201)…
        assertThat(alta.solicitud().getId()).isEqualTo(ganadora);
        assertThat(alta.codigo()).isEqualTo(201);

        // …y la perdedora hizo rollback completo: ni su solicitud ni sus
        // avisos del outbox se han quedado en BD.
        Integer solicitudes = jdbc.queryForObject(
                "SELECT COUNT(*) FROM solicitudes WHERE email_contacto = ?", Integer.class, email);
        assertThat(solicitudes).isEqualTo(1);
        Integer avisos = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notificaciones_outbox WHERE solicitud_id = ?",
                Integer.class, ganadora);
        assertThat(avisos).isZero();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Mismo contenido que {@code FixturesProfesionales.solicitud(email, "fontanero")}. */
    private static NuevaSolicitudCommand comando(String email) {
        return new NuevaSolicitudCommand("Contacto It", email, null, "It-Municipio",
                FixturesProfesionales.DESCRIPCION, List.of("fontanero"));
    }
}
