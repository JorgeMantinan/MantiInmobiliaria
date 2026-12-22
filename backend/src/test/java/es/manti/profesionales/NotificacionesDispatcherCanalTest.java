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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Gate de cuota POR CANAL (issue #143): la espera que impone un 429 de Brevo
 * sólo silencia EMAIL —Telegram sigue despachando en la MISMA pasada— y se
 * libera con {@code reiniciarEsperaCuota} para no esperar el Retry-After real
 * en la suite.
 *
 * <p>El lado del 429 como fallo reintentable con espera lo cubren
 * {@code BrevoEmailAdapterTest} y {@code TelegramBotAdapterTest}; el tope
 * superior de la espera, {@code NotificacionesDispatcherEsperaTest}.</p>
 *
 * <p><b>Contexto propio (deuda técnica #8, barrido de contextos).</b> Esta
 * clase y {@link NotificacionesDispatcherTest} comparten la MISMA clave de
 * caché de contextos (mismas properties, mismo perfil y los mismos
 * {@code @MockitoBean}), así que heredan el MISMO bean
 * {@link NotificacionesDispatcher}, que guarda estado mutable en memoria:
 * el gate {@code noEnviarAntesDe} por canal (esta clase lo IMPONE con el 429
 * de un Retry-After de 1 h) y el flag {@code alertaTopeEmitida}. Sin
 * aislamiento, una corrida de esta clase dejaba el gate de EMAIL silenciado
 * para los tests de {@code NotificacionesDispatcherTest} si el reinicio de
 * {@code @BeforeEach/@AfterEach} no llegaba a ejecutarse (el orden de
 * ejecución de JUnit no está garantizado). La property inocua
 * {@code manti.test.grupo} separa las claves de contexto: cada clase
 * recibe SU dispatcher, sin pagar la recreación de un
 * {@code @DirtiesContext}.</p>
 */
@SpringBootTest(properties = {
        "manti.notificaciones.enabled=true",
        "manti.test.grupo=outbox-dispatcher-canal"
})
@ActiveProfiles("test")
class NotificacionesDispatcherCanalTest {

    private static final String DESTINO = "it-pro-canal@example.com";
    private static final String CHAT_ID = "-100999";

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
                jdbc, "it-sol-canal-" + fijo() + "@example.com", "fontanero");
        dispatcher.reiniciarEsperaCuota();
    }

    @AfterEach
    void limpiar() {
        dispatcher.reiniciarEsperaCuota();
        FixturesProfesionales.limpiar(jdbc);
    }

    @Test
    void despachar_con429DeBrevo_silenciaSoloEmailYTelegramSigueEnviando() {
        long email = filaEmail();
        long telegramFila = filaTelegram();
        doThrow(NotificacionException.reintentable(
                        "Brevo limitó el envío por cuota (HTTP 429)", Duration.ofHours(1)))
                .doNothing()
                .when(this.email).enviar(any(), any(), any());

        dispatcher.despachar();

        // El 429 de Brevo NO apaga Telegram: la fila de Telegram sale en la
        // MISMA pasada (issue #143).
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, telegramFila)).isEqualTo("ENVIADA");
        verify(telegram).enviar(eq(CHAT_ID), anyString());
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, email)).isEqualTo("PENDIENTE");
        assertThat(entero(email, "intentos")).isZero();
        verify(this.email, times(1)).enviar(anyString(), anyString(), anyString());

        // El gate de EMAIL sigue activo: la siguiente pasada no vuelve a llamar.
        dispatcher.despachar();
        verify(this.email, times(1)).enviar(anyString(), anyString(), anyString());

        // Pasada la espera, el email se reanuda — con UN sólo intento consumido
        // en todo el ciclo (el 429 no quema reintentos).
        dispatcher.reiniciarEsperaCuota();
        dispatcher.despachar();
        verify(this.email, times(2)).enviar(anyString(), anyString(), anyString());
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, email)).isEqualTo("ENVIADA");
        assertThat(entero(email, "intentos")).isEqualTo(1);
    }

    /** Caso espejo: el gate de un 429 de TELEGRAM no debe silenciar al EMAIL. */
    @Test
    void despachar_con429DeTelegram_silenciaSoloTelegramYElEmailSigueSaliendo() {
        long telegramFila = filaTelegram();
        long emailPasada = filaEmail();
        doThrow(NotificacionException.reintentable(
                        "Telegram limitó el envío (HTTP 429)", Duration.ofHours(1)))
                .doNothing()
                .when(telegram).enviar(any(), any());

        dispatcher.despachar();

        // Misma pasada: EMAIL sale ENVIADA y TELEGRAM queda PENDIENTE sin
        // consumir intentos (el 429 sólo afecta a SU canal).
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, emailPasada)).isEqualTo("ENVIADA");
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, telegramFila)).isEqualTo("PENDIENTE");
        assertThat(entero(telegramFila, "intentos")).isZero();
        verify(telegram, times(1)).enviar(anyString(), anyString());

        // Pasada siguiente con el gate de TELEGRAM activo: un email NUEVO
        // sigue saliendo — el javadoc del despachador promete "y al revés".
        long emailConGate = filaEmail();
        dispatcher.despachar();
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, emailConGate)).isEqualTo("ENVIADA");
        verify(telegram, times(1)).enviar(anyString(), anyString());

        // Pasada la espera, Telegram se reanuda con UN sólo intento consumido.
        dispatcher.reiniciarEsperaCuota();
        dispatcher.despachar();
        verify(telegram, times(2)).enviar(anyString(), anyString());
        assertThat(FixturesProfesionales.estadoOutbox(jdbc, telegramFila)).isEqualTo("ENVIADA");
        assertThat(entero(telegramFila, "intentos")).isEqualTo(1);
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

    private long filaTelegram() {
        return jdbc.queryForObject("""
                INSERT INTO notificaciones_outbox
                    (solicitud_id, canal, destinatario_tipo, destinatario_id, destino,
                     asunto, cuerpo, estado, intentos)
                VALUES (?, 'TELEGRAM', 'GRUPO', NULL, ?, 'Asunto de prueba',
                        'Nueva solicitud en It-Municipio', 'PENDIENTE', 0)
                RETURNING id
                """, Long.class, solicitud, CHAT_ID);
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
