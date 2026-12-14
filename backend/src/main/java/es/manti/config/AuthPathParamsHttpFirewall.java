package es.manti.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.web.firewall.FirewalledRequest;
import org.springframework.security.web.firewall.HttpFirewall;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.security.web.firewall.StrictHttpFirewall;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Firewall que relaja <b>sólo</b> la restricción de {@code ;} (path params)
 * bajo {@code /api/v1/auth/}: los filtros de auth ({@code AuthRequestPath})
 * normalizan la ruta (sin {@code ;params} y decodificada), así que las
 * variantes {@code /login;foo=1} o {@code /%6Cogin} caen en la misma ventana
 * de rate limit y en la misma protección CSRF que la ruta canónica.
 *
 * <p>El resto de rutas conserva {@link StrictHttpFirewall} por defecto, que
 * sigue rechazando {@code ;}, {@code //}, {@code ..}, {@code %2f}, etc.</p>
 *
 * <p>Un rechazo NO llega ni al dispatcher (no hay handler) ni al access log,
 * así que este log es su <b>único</b> rastro: por eso se registra en
 * {@code warn}, pero con throttling para que un escáner no lo llene (review
 * PR135). Ver {@link #registrarRechazo}.</p>
 */
@Slf4j
public class AuthPathParamsHttpFirewall implements HttpFirewall {

    /** Sólo se relaja el punto y coma; el resto de reglas siguen estrictas. */
    static final String SUBARBOL_AUTH = "/api/v1/auth/";

    /** Ventana del throttling del {@code warn} de seguridad (review PR135). */
    static final long VENTANA_WARN_MS = 60_000L;

    private final StrictHttpFirewall estricta = new StrictHttpFirewall();

    private final StrictHttpFirewall conPathParams = construirConPathParams();

    /**
     * Marca de la última ventana en la que ya se avisó en {@code warn}. Sólo
     * se escribe desde {@link #registrarRechazo}; es {@code package} para que
     * el test pueda comprobar la ventana sin dormir.
     */
    private final AtomicLong ultimaAlertaWarn = new AtomicLong(0);

    /** Reloj de la ventana (inyectable: el test no tiene por qué esperar 60 s). */
    private final LongSupplier reloj;

    public AuthPathParamsHttpFirewall() {
        this(System::currentTimeMillis);
    }

    AuthPathParamsHttpFirewall(LongSupplier reloj) {
        this.reloj = reloj;
    }

    private static StrictHttpFirewall construirConPathParams() {
        StrictHttpFirewall firewall = new StrictHttpFirewall();
        firewall.setAllowSemicolon(true);
        return firewall;
    }

    @Override
    public FirewalledRequest getFirewalledRequest(HttpServletRequest request) throws RequestRejectedException {
        String uri = request.getRequestURI();
        boolean esRutaAuth = uri != null && uri.startsWith(SUBARBOL_AUTH);
        try {
            return (esRutaAuth ? conPathParams : estricta).getFirewalledRequest(request);
        } catch (RequestRejectedException rechazada) {
            registrarRechazo(uri, rechazada);
            throw rechazada;
        }
    }

    /**
     * El rechazo de la firewall es el <b>único</b> rastro de los sondeos con
     * {@code ..}, {@code //}, {@code %2f}…: no llegan al dispatcher ni al
     * access log, así que se registra en {@code warn} (antes de la review
     * PR135 iba a {@code debug} y el rastro desaparecía).
     *
     * <p>Un escáner puede cientos de rechazos por segundo, así que sólo la
     * <b>primera</b> rechazada de cada ventana de {@value #VENTANA_WARN_MS} ms
     * sube a {@code warn}; el resto va a {@code debug}. Se gana la señal
     * (sabes que te están sondeando, con frecuencia acotada) sin llenar el
     * log. El {@code warn} se conserva aunque haya varios hilos a la vez:
     * sólo gana la ventana el que gana el {@code compareAndSet}.</p>
     */
    void registrarRechazo(String uri, RequestRejectedException rechazada) {
        long ahora = reloj.getAsLong();
        long anterior = ultimaAlertaWarn.get();
        boolean primeraDeLaVentana = ahora - anterior >= VENTANA_WARN_MS
                && ultimaAlertaWarn.compareAndSet(anterior, ahora);
        if (primeraDeLaVentana) {
            log.warn("Petición rechazada por el firewall: {} ({})", uri, rechazada.getMessage());
        } else {
            log.debug("Petición rechazada por el firewall: {} ({})", uri, rechazada.getMessage());
        }
    }

    @Override
    public HttpServletResponse getFirewalledResponse(HttpServletResponse response) {
        return response;
    }
}
