package es.manti.profesionales;

import es.manti.profesionales.application.NotificacionesDispatcher;
import es.manti.shared.notificaciones.EmailNotificadorPort;
import es.manti.profesionales.domain.TelegramNotificadorPort;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Techo por ORIGEN del tope de envíos (issue #143): con el tope en 2, UNA IP
 * sólo puede gastar 2 envíos en la ventana —sus filas restantes quedan
 * PENDIENTE sin consumir intentos— mientras las filas de OTRA IP y las SIN
 * origen (alertas) siguen saliendo. Así unas pocas IPs no llenan el cupo
 * global y retrasan a los demás.
 */
@SpringBootTest(properties = {
        "manti.notificaciones.enabled=true",
        "manti.notificaciones.tope-por-origen=2"
})
@ActiveProfiles("test")
class NotificacionesDispatcherOrigenTest {

    private static final String DESTINO = "it-pro-origen@example.com";
    private static final String IP_SATURADA = "203.0.113.7";
    private static final String IP_LIBRE = "198.51.100.9";

    @MockitoBean
    private EmailNotificadorPort email;

    @MockitoBean
    private TelegramNotificadorPort telegram;

    @Autowired
    private NotificacionesDispatcher dispatcher;

    @Autowired
    private JdbcTemplate jdbc;

    private long solicitud;
    private long profesional;

    @BeforeEach
    void fixtures() {
        reset(email, telegram);
        jdbc.update("DELETE FROM notificaciones_outbox WHERE solicitud_id IN "
                + "(SELECT id FROM solicitudes WHERE email_contacto LIKE 'it-%@example.com')");
        profesional = FixturesProfesionales.profesional(
                jdbc, DESTINO, "ACTIVO", "fontanero");
        solicitud = FixturesProfesionales.solicitud(
                jdbc, "it-sol-origen-" + fijo() + "@example.com", "fontanero");
        dispatcher.reiniciarEsperaCuota();
    }

    @AfterEach
    void limpiar() {
        dispatcher.reiniciarEsperaCuota();
        FixturesProfesionales.limpiar(jdbc);
    }

    @Test
    void despachar_conUnaIpEnSuTope_laRetieneYLasDemasFilasSiguenSaliendo() {
        long saturada1 = insertar(IP_SATURADA);
        long saturada2 = insertar(IP_SATURADA);
        long saturada3 = insertar(IP_SATURADA);
        long libre = insertar(IP_LIBRE);
        long sinOrigen = insertar(null);

        dispatcher.despachar();

        // La IP saturada sólo gastó SU cupo (2): la 3ª fila queda intacta.
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, saturada1)).isEqualTo("ENVIADA");
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, saturada2)).isEqualTo("ENVIADA");
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, saturada3)).isEqualTo("PENDIENTE");
        assertThat(entero(saturada3, "intentos"))
                .as("la fila retenida no consume intentos")
                .isZero();
        // Otra IP y las filas SIN origen (alertas, issue #96) no se limitan.
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, libre)).isEqualTo("ENVIADA");
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, sinOrigen)).isEqualTo("ENVIADA");
        verify(email, times(4)).enviar(anyString(), anyString(), anyString());

        // Pasada siguiente: la query ya excluye a la IP saturada, así que su
        // fila retenida NO vuelve a intentarse mientras siga en el tope.
        dispatcher.despachar();
        verify(email, times(4)).enviar(anyString(), anyString(), anyString());
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, saturada3)).isEqualTo("PENDIENTE");
        assertThat(entero(saturada3, "intentos")).isZero();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private long insertar(String origenIp) {
        return jdbc.queryForObject("""
                INSERT INTO notificaciones_outbox
                    (solicitud_id, canal, destinatario_tipo, destinatario_id, destino,
                     asunto, cuerpo, estado, intentos, origen_ip)
                VALUES (?, 'EMAIL', 'PROFESIONAL', ?, ?, 'Asunto de prueba',
                        '<p>Cuerpo de prueba</p>', 'PENDIENTE', 0, ?)
                RETURNING id
                """, Long.class, solicitud, profesional, DESTINO, origenIp);
    }

    private int entero(long fila, String columna) {
        return ((Number) jdbc.queryForObject(
                "SELECT " + columna + " FROM notificaciones_outbox WHERE id = ?",
                Object.class, fila)).intValue();
    }

    private static String fijo() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
