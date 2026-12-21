package es.manti.profesionales;

import es.manti.profesionales.application.NotificacionesDispatcher;
import es.manti.shared.notificaciones.EmailNotificadorPort;
import es.manti.shared.notificaciones.NotificacionException;
import es.manti.profesionales.domain.TelegramNotificadorPort;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Cuota del proveedor (issue #44): un 429 de Brevo NO puede quemar los
 * intentos de la fila ni marcarla FALLIDA — la cuota se recarga y el envío
 * debe reanudarse. La fila queda PENDIENTE con el error, el canal EMAIL
 * queda en espera (gate por canal, issue #143) y el despachador no vuelve a
 * llamar hasta pase la espera (aquí se libera a mano con
 * {@code reiniciarEsperaCuota} para no esperar el Retry-After real en la
 * suite).
 *
 * <p>El otro lado del issue —el429 se clasifique reintentable con la espera
 * del {@code Retry-After}— lo cubre {@code BrevoEmailAdapterTest}.</p>
 */
@SpringBootTest(properties = {
        "manti.notificaciones.enabled=true",
        "manti.notificaciones.tope-por-hora=100000"
})
@ActiveProfiles("test")
class NotificacionesDispatcherCuotaTest {

    private static final String DESTINO = "it-pro-cuota@example.com";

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
        // Estado limpio de pruebas anteriores (sólo fixtures it-*)
        jdbc.update("DELETE FROM notificaciones_outbox WHERE solicitud_id IN "
                + "(SELECT id FROM solicitudes WHERE email_contacto LIKE 'it-%@example.com')");
        profesional = FixturesProfesionales.profesional(
                jdbc, DESTINO, "ACTIVO", "fontanero");
        solicitud = FixturesProfesionales.solicitud(
                jdbc, "it-sol-cuota-" + fijo() + "@example.com", "fontanero");
        dispatcher.reiniciarEsperaCuota();
    }

    @AfterEach
    void limpiar() {
        FixturesProfesionales.limpiar(jdbc);
    }

    @Test
    void despachar_con429_noQuemaIntentosYEsperaAntesDeReintentar() {
        long fila = filaEmail();
        // 1ª llamada: 429 con Retry-After. A partir de la 2ª, sale bien.
        doThrow(NotificacionException.reintentable(
                        "Brevo limitó el envío por cuota (HTTP 429)", Duration.ofSeconds(60)))
                .doNothing()
                .when(email).enviar(any(), any(), any());

        dispatcher.despachar();

        // La fila NO consume intentos ni cae a FALLIDA: sigue PENDIENTE con
        // el error de cuota a la vista.
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, fila)).isEqualTo("PENDIENTE");
        assertThat(entero(fila, "intentos")).isZero();
        assertThat(campo(fila, "ultimo_error")).asString().contains("429");
        verify(email, times(1)).enviar(anyString(), anyString(), anyString());

        // La espera sigue activa: la siguiente pasada NO vuelve a llamar.
        dispatcher.despachar();
        verify(email, times(1)).enviar(anyString(), anyString(), anyString());

        // Pasada la espera, reintenta y esta vez la fila sale — con un SOLO
        // intento consumido en todo el ciclo.
        dispatcher.reiniciarEsperaCuota();
        dispatcher.despachar();
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, fila)).isEqualTo("ENVIADA");
        assertThat(entero(fila, "intentos")).isEqualTo(1);
        assertThat(campo(fila, "ultimo_error")).isNull();
        verify(email, times(2)).enviar(anyString(), anyString(), anyString());
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private long filaEmail() {
        return jdbc.queryForObject("""
                INSERT INTO notificaciones_outbox
                    (solicitud_id, canal, destinatario_tipo, destinatario_id, destino,
                     asunto, cuerpo, estado, intentos)
                VALUES (?, 'EMAIL', 'PROFESIONAL', ?, ?, 'Asunto de prueba',
                        '<p>Cuerpo de prueba</p>', 'PENDIENTE', 0)
                RETURNING id
                """, Long.class, solicitud, profesional, DESTINO);
    }

    private Object campo(long fila, String columna) {
        return jdbc.queryForObject(
                "SELECT " + columna + " FROM notificaciones_outbox WHERE id = ?",
                Object.class, fila);
    }

    private int entero(long fila, String columna) {
        return ((Number) campo(fila, columna)).intValue();
    }

    private static String fijo() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
