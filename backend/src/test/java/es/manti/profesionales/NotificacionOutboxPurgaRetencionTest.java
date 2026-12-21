package es.manti.profesionales;

import es.manti.profesionales.application.NotificacionOutboxPurgaService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La retención del outbox es CONFIGURABLE ({@code manti.purgas.outbox-dias}):
 * aquí se baja a 5 días para comprobar que la propiedad se aplica de verdad y
 * no sólo el default 30 de {@code application.yml}.
 *
 * <p>Contexto de Spring PROPIO (propiedades distintas ⇒ bean distinto), como
 * hacen LoginBackoffTest y demás clases con overrides.</p>
 */
@SpringBootTest(properties = "manti.purgas.outbox-dias=5")
@ActiveProfiles("test")
class NotificacionOutboxPurgaRetencionTest {

    @Autowired
    private NotificacionOutboxPurgaService purga;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void limpiarFixtures() {
        FixturesProfesionales.limpiar(jdbc);
    }

    @Test
    void purgar_conRetencionDe5Dias_respetaLaPropiedadConfigurada() {
        String enviadaFueraDeRetencion = insertar("ENVIADA", 10);
        String enviadaDentroDeRetencion = insertar("ENVIADA", 3);
        String fallidaFueraDeRetencion = insertar("FALLIDA", 12);
        String pendienteVieja = insertar("PENDIENTE", 100);

        int borradas = purga.purgar();

        assertThat(borradas).as("retención 5 días → deben salir las de 10 y las de 12")
                .isGreaterThanOrEqualTo(2);
        assertThat(existe(enviadaFueraDeRetencion)).isFalse();
        assertThat(existe(fallidaFueraDeRetencion))
                .as("FALLIDA usa el DOBLE (2×5=10) → 12 días se borra").isFalse();
        assertThat(existe(enviadaDentroDeRetencion))
                .as("ENVIADA de 3 días < 5 → se conserva").isTrue();
        assertThat(existe(pendienteVieja)).as("PENDIENTE jamás").isTrue();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private String insertar(String estado, int diasAtras) {
        long solicitud = FixturesProfesionales.solicitud(jdbc, email(), "fontanero");
        String destino = "chat-ret-" + UUID.randomUUID();
        jdbc.update("""
                        INSERT INTO notificaciones_outbox
                            (solicitud_id, canal, destinatario_tipo, destino, asunto, cuerpo,
                             estado, intentos, creado_en)
                        VALUES (?, 'TELEGRAM', 'GRUPO', ?, 'Asunto de purga', 'Cuerpo de purga',
                                ?, 3, now() - make_interval(days => ?))
                        """,
                solicitud, destino, estado, diasAtras);
        return destino;
    }

    private boolean existe(String destino) {
        Integer total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notificaciones_outbox WHERE destino = ?",
                Integer.class, destino);
        return total != null && total > 0;
    }

    private static String email() {
        return "it-outbox-ret-" + UUID.randomUUID() + "@example.com";
    }
}
