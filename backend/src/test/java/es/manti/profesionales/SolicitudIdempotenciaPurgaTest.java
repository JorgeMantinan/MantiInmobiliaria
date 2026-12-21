package es.manti.profesionales;

import es.manti.profesionales.application.SolicitudIdempotenciaPurgaService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Barrido de caducidad de las claves {@code Idempotency-Key} (issue #48): hace
 * real el comentario de la migración V4 sobre
 * {@code idx_solicitudes_idempotencia_creado_en} («creado_en indexado para el
 * barrido de caducidad»), que hasta ahora prometía una purga inexistente.
 *
 * <p>El job programado está apagado en el perfil de test
 * ({@code manti.purgas.enabled=false}); aquí se invoca la acción a mano.</p>
 */
@SpringBootTest
@ActiveProfiles("test")
class SolicitudIdempotenciaPurgaTest {

    @Autowired
    private SolicitudIdempotenciaPurgaService purga;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void limpiarFixtures() {
        FixturesProfesionales.limpiar(jdbc);
    }

    @Test
    void purgar_borraSoloLasClavesCaducadasYConservaLasRecientes() {
        String caducada = clave();
        String reciente = clave();
        long solicitud = FixturesProfesionales.solicitud(jdbc, email(), "fontanero");
        registrar(solicitud, caducada);
        registrar(solicitud, reciente);
        jdbc.update("UPDATE solicitudes_idempotencia SET creado_en = now() - interval '40 days' "
                + "WHERE clave = ?", caducada);

        int borradas = purga.purgar();

        assertThat(borradas).isGreaterThanOrEqualTo(1);
        assertThat(existe(caducada)).isFalse();
        assertThat(existe(reciente)).isTrue();
    }

    @Test
    void purgar_sinClavesCaducadas_noTocaNada() {
        String reciente = clave();
        long solicitud = FixturesProfesionales.solicitud(jdbc, email(), "fontanero");
        registrar(solicitud, reciente);

        int borradas = purga.purgar();

        assertThat(borradas).isZero();
        assertThat(existe(reciente)).isTrue();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void registrar(long solicitud, String clave) {
        jdbc.update("INSERT INTO solicitudes_idempotencia (clave, solicitud_id, codigo) "
                + "VALUES (?, ?, 201)", clave, solicitud);
    }

    private boolean existe(String clave) {
        Integer total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM solicitudes_idempotencia WHERE clave = ?",
                Integer.class, clave);
        return total != null && total > 0;
    }

    private static String clave() {
        return "idem-purga-" + UUID.randomUUID();
    }

    private static String email() {
        return "it-sol-purga-" + UUID.randomUUID() + "@example.com";
    }
}
