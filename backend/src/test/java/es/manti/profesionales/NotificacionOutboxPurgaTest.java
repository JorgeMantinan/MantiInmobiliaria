package es.manti.profesionales;

import es.manti.profesionales.application.NotificacionOutboxPurgaJob;
import es.manti.profesionales.application.NotificacionOutboxPurgaService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Purga de retención del outbox (retención de PII del PR #152): la tabla
 * {@code notificaciones_outbox} crecía SIN LÍMITE y con ella la
 * {@code origen_ip} de cada fila.
 *
 * <p>En el perfil de test el job está desactivado
 * ({@code manti.purgas.enabled=false}), así que aquí se invoca la acción a
 * mano y se comprueba además que el bean del job no existe.</p>
 */
@SpringBootTest
@ActiveProfiles("test")
class NotificacionOutboxPurgaTest {

    @Autowired
    private NotificacionOutboxPurgaService purga;

    @Autowired
    private ObjectProvider<NotificacionOutboxPurgaJob> job;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void limpiarFixtures() {
        FixturesProfesionales.limpiar(jdbc);
    }

    @Test
    void purgar_borraSoloLasFilasTerminadasFueraDeRetencion() {
        String enviadaVieja = insertar("ENVIADA", 40, "203.0.113.10");
        String enviadaReciente = insertar("ENVIADA", 10, "203.0.113.11");
        String enviadaCreadaViejaEnviadaHoy = insertarEnviadaHacePoco();
        String fallidaVieja = insertar("FALLIDA", 70, null);
        String fallidaReciente = insertar("FALLIDA", 40, null);
        String pendienteVieja = insertar("PENDIENTE", 90, null);

        int borradas = purga.purgar();

        assertThat(borradas).as("alguna fila antigua debe borrarse").isGreaterThanOrEqualTo(2);
        assertThat(existe(enviadaVieja)).as("ENVIADA de hace 40 días → borrada").isFalse();
        assertThat(existe(enviadaReciente)).as("ENVIADA de hace 10 días → se conserva").isTrue();
        assertThat(existe(enviadaCreadaViejaEnviadaHoy))
                .as("ENVIADA creada hace 40 días pero enviada HOY → se conserva: la retención "
                        + "se ancla en enviado_en (borrarla ahora infracuentaría el tope de 1 h)")
                .isTrue();
        assertThat(existe(fallidaVieja)).as("FALLIDA de hace 70 días (> 2×30) → borrada").isFalse();
        assertThat(existe(fallidaReciente))
                .as("FALLIDA de hace 40 días (< 2×30) → se conserva para diagnosticar").isTrue();
        assertThat(existe(pendienteVieja))
                .as("PENDIENTE NUNCA se toca, por vieja que sea").isTrue();
    }

    /** La IP (PII) se va con la fila: no queda ninguna copia huérfana. */
    @Test
    void purgar_eliminaTambienLaOrigenIpDeLaFilaBorrada() {
        String ip = "198.51.100." + (1 + UUID.randomUUID().hashCode() % 200);
        String enviadaVieja = insertar("ENVIADA", 40, ip);

        purga.purgar();

        assertThat(existe(enviadaVieja)).isFalse();
        assertThat(contarIp(ip))
                .as("la IP no debe sobrevivir a su fila (retención de PII, PR #152)")
                .isZero();
    }

    /** Segunda pasada: idempotente y sin tocar nada de lo que queda. */
    @Test
    void purgar_repetida_noTocaLasFilasConservadas() {
        String enviadaReciente = insertar("ENVIADA", 10, null);
        String pendienteVieja = insertar("PENDIENTE", 90, null);

        purga.purgar();
        purga.purgar();

        assertThat(existe(enviadaReciente)).isTrue();
        assertThat(existe(pendienteVieja)).isTrue();
    }

    /** El perfil de test desactiva el job (manti.purgas.enabled=false). */
    @Test
    void job_noSeCrea_enElPerfilDeTest() {
        assertThat(job.getIfAvailable())
                .as("NotificacionOutboxPurgaJob no debe existir con manti.purgas.enabled=false")
                .isNull();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private String insertar(String estado, int diasAtras, String origenIp) {
        long solicitud = FixturesProfesionales.solicitud(jdbc, email(), "fontanero");
        String destino = "chat-purga-" + UUID.randomUUID();
        jdbc.update("""
                        INSERT INTO notificaciones_outbox
                            (solicitud_id, canal, destinatario_tipo, destino, asunto, cuerpo,
                             estado, intentos, creado_en, origen_ip)
                        VALUES (?, 'TELEGRAM', 'GRUPO', ?, 'Asunto de purga', 'Cuerpo de purga',
                                ?, 3, now() - make_interval(days => ?), ?)
                        """,
                solicitud, destino, estado, diasAtras, origenIp);
        return destino;
    }

    /** ENVIADA creada hace 40 días pero enviada AHORA: la retención se ancla en {@code enviado_en}. */
    private String insertarEnviadaHacePoco() {
        long solicitud = FixturesProfesionales.solicitud(jdbc, email(), "fontanero");
        String destino = "chat-purga-" + UUID.randomUUID();
        jdbc.update("""
                        INSERT INTO notificaciones_outbox
                            (solicitud_id, canal, destinatario_tipo, destino, asunto, cuerpo,
                             estado, intentos, creado_en, enviado_en)
                        VALUES (?, 'TELEGRAM', 'GRUPO', ?, 'Asunto de purga', 'Cuerpo de purga',
                                'ENVIADA', 1, now() - interval '40 days', now())
                        """,
                solicitud, destino);
        return destino;
    }

    private boolean existe(String destino) {
        Integer total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notificaciones_outbox WHERE destino = ?",
                Integer.class, destino);
        return total != null && total > 0;
    }

    private int contarIp(String ip) {
        Integer total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notificaciones_outbox WHERE origen_ip = ?",
                Integer.class, ip);
        return total == null ? 0 : total;
    }

    private static String email() {
        return "it-outbox-purga-" + UUID.randomUUID() + "@example.com";
    }
}
