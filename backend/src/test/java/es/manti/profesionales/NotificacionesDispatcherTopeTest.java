package es.manti.profesionales;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import es.manti.profesionales.application.NotificacionesDispatcher;
import es.manti.shared.notificaciones.EmailNotificadorPort;
import es.manti.profesionales.domain.TelegramNotificadorPort;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Tope GLOBAL de envíos por hora del despachador (issue #44): con el tope en
 * 2 y UN envío ya contado en la ventana, sólo cabe UNO más — la primera fila
 * se envía y la segunda queda cortada en mitad de la pasada.
 *
 * <p>Las dos propiedades del corte, juntas: (1) las filas cortadas siguen
 * PENDIENTE con cero intentos (no se pierden ni consumen presupuesto de
 * reintentos) y (2) el corte dispara UNA alerta en el log. Los envíos
 * normales sin tope los cubre {@link NotificacionesDispatcherTest}.</p>
 */
@SpringBootTest(properties = {
        "manti.notificaciones.enabled=true",
        "manti.notificaciones.tope-por-hora=2"
})
@ActiveProfiles("test")
class NotificacionesDispatcherTopeTest {

    private static final String DESTINO = "it-pro-tope@example.com";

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
    private ListAppender<ILoggingEvent> registro;

    @BeforeEach
    void fixtures() {
        reset(email, telegram);
        jdbc.update("DELETE FROM notificaciones_outbox WHERE solicitud_id IN "
                + "(SELECT id FROM solicitudes WHERE email_contacto LIKE 'it-%@example.com')");
        profesional = FixturesProfesionales.profesional(
                jdbc, DESTINO, "ACTIVO", "fontanero");
        solicitud = FixturesProfesionales.solicitud(
                jdbc, "it-sol-tope-" + fijo() + "@example.com", "fontanero");

        Logger logger = (Logger) LoggerFactory.getLogger(NotificacionesDispatcher.class);
        registro = new ListAppender<>();
        registro.start();
        logger.addAppender(registro);

        // El hueco del tope (2) ya está medio ocupado por UN envío real de la
        // ventana: sólo queda plaza para UNA fila más.
        insertar("ENVIADA", 1, "NOW()");
        insertar("PENDIENTE", 0, null);
        insertar("PENDIENTE", 0, null);
    }

    @AfterEach
    void limpiar() {
        Logger logger = (Logger) LoggerFactory.getLogger(NotificacionesDispatcher.class);
        logger.detachAppender(registro);
        FixturesProfesionales.limpiar(jdbc);
    }

    @Test
    void despachar_conElTopeAlcanzado_cortaElEnvioDejaPendientesYAlerta() {
        long[] filas = pendientes();

        dispatcher.despachar();

        // Sólo cabía UN envío más: la primera fila sale y la segunda queda
        // intacta (PENDIENTE, cero intentos — no se pierde).
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, filas[0])).isEqualTo("ENVIADA");
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, filas[1])).isEqualTo("PENDIENTE");
        assertThat(entero(filas[1], "intentos")).isZero();
        verify(email, times(1)).enviar(anyString(), anyString(), anyString());

        // La alerta de cuota se emite (una sola vez por disparo).
        assertThat(registro.list)
                .extracting(ILoggingEvent::getFormattedMessage)
                .anySatisfy(mensaje -> assertThat(mensaje)
                        .contains("ALERTA de cuota")
                        .contains("tope global"));

        // Una pasada nueva con el tope todavía lleno NO envía nada más…
        dispatcher.despachar();
        verify(email, times(1)).enviar(anyString(), anyString(), anyString());
        // …y la alerta no se repite en cada pasada (15 s de ruido otherwise).
        long alertas = registro.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .filter(mensaje -> mensaje.contains("ALERTA de cuota"))
                .count();
        assertThat(alertas).isEqualTo(1);
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, filas[1])).isEqualTo("PENDIENTE");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Ids de las filas PENDIENTE de esta prueba, en el orden del despacho. */
    private long[] pendientes() {
        return jdbc.queryForList(
                "SELECT id FROM notificaciones_outbox WHERE solicitud_id = ? AND estado = 'PENDIENTE' "
                        + "ORDER BY creado_en ASC, id ASC",
                Long.class, solicitud).stream().mapToLong(Long::longValue).toArray();
    }

    private void insertar(String estado, int intentos, String enviadoEn) {
        jdbc.update("""
                INSERT INTO notificaciones_outbox
                    (solicitud_id, canal, destinatario_tipo, destinatario_id, destino,
                     asunto, cuerpo, estado, intentos, enviado_en)
                VALUES (?, 'EMAIL', 'PROFESIONAL', ?, ?, 'Asunto de prueba',
                        '<p>Cuerpo de prueba</p>', ?, ?, %s)
                """.formatted(enviadoEn == null ? "NULL" : enviadoEn),
                solicitud, profesional, DESTINO, estado, intentos);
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
