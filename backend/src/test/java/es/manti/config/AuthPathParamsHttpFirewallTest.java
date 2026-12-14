package es.manti.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.firewall.RequestRejectedException;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Throttling del {@code warn} de seguridad de la firewall (review PR135): el
 * rechazo es el único rastro de un sondeo, así que NO puede quedarse en
 * {@code debug}, pero tampoco puede llenar el log. Una ventana de 60 s: la
 * primera rechazada en {@code warn}, el resto en {@code debug}.
 *
 * <p>Se inyecta el reloj para poder comprobar la ventana sin dormir
 * ({@code Thread.sleep} está prohibido en la suite).</p>
 */
class AuthPathParamsHttpFirewallTest {

    private final AtomicLong reloj = new AtomicLong(1_000_000L);

    private AuthPathParamsHttpFirewall firewall;

    private Logger logger;
    private Level nivelOriginal;
    private ListAppender<ILoggingEvent> registro;

    @BeforeEach
    void configurar() {
        firewall = new AuthPathParamsHttpFirewall(reloj::get);
        logger = (Logger) LoggerFactory.getLogger(AuthPathParamsHttpFirewall.class);
        nivelOriginal = logger.getLevel();
        logger.setLevel(Level.DEBUG);   // sin esto no se emite el debug
        registro = new ListAppender<>();
        registro.start();
        logger.addAppender(registro);
    }

    @AfterEach
    void limpiar() {
        logger.detachAppender(registro);
        logger.setLevel(nivelOriginal);
    }

    @Test
    void rechazosSeguidos_soloElPrimeroDeLaVentanaSubeAWarn() {
        firewall.registrarRechazo("/sondeo/..", rechazo());
        firewall.registrarRechazo("/sondeo/..", rechazo());
        firewall.registrarRechazo("/sondeo/..", rechazo());

        assertThat(mensajesDe(Level.WARN))
                .hasSize(1)
                .anySatisfy(m -> assertThat(m).contains("/sondeo/.."));
        assertThat(mensajesDe(Level.DEBUG)).hasSize(2);
    }

    @Test
    void pasadaLaVentana_vuelveAAvisarEnWarn() {
        firewall.registrarRechazo("/sondeo", rechazo());          // ventana 1 → warn
        reloj.addAndGet(AuthPathParamsHttpFirewall.VENTANA_WARN_MS);
        firewall.registrarRechazo("/sondeo", rechazo());          // ventana 2 → warn
        firewall.registrarRechazo("/sondeo", rechazo());          // misma ventana → debug

        assertThat(mensajesDe(Level.WARN)).hasSize(2);
        assertThat(mensajesDe(Level.DEBUG)).hasSize(1);
    }

    /**
     * Cableado: un rechazo REAL de {@link StrictHttpFirewall} pasa por
     * {@link AuthPathParamsHttpFirewall#registrarRechazo} y sale en {@code warn}.
     */
    @Test
    void peticionRechazadaPorLaFirewall_seRegistraEnWarn() {
        MockHttpServletRequest sondeo = new MockHttpServletRequest();
        sondeo.setRequestURI("/api/v1/../../etc/passwd");

        assertThatThrownBy(() -> firewall.getFirewalledRequest(sondeo))
                .isInstanceOf(RequestRejectedException.class);

        assertThat(mensajesDe(Level.WARN))
                .hasSize(1)
                .anySatisfy(m -> assertThat(m).contains("/api/v1/../../etc/passwd"));
    }

    private static RequestRejectedException rechazo() {
        return new RequestRejectedException("URL no normalizada");
    }

    private List<String> mensajesDe(Level nivel) {
        return registro.list.stream()
                .filter(evento -> evento.getLevel() == nivel)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }
}
