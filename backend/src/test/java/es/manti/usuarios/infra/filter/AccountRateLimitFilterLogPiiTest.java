package es.manti.usuarios.infra.filter;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import es.manti.usuarios.application.IntentosLogin;
import es.manti.usuarios.application.LoginProteccionProperties;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Issue #45 — el filtro de protección de login rechaza un cuerpo ilegible
 * ANTES del controlador y lo deja constancia en un log de debug. Ese mensaje
 * sólo puede llevar el TIPO de la excepción: el de un parseo fallido de
 * Jackson puede arrastrar fragmentos del cuerpo (email y password del login).
 */
class AccountRateLimitFilterLogPiiTest {

    @Test
    void loginConJsonIgible_elLogNoArrastraElCuerpo() throws Exception {
        String local = "victima-" + UUID.randomUUID();
        String email = local + "@example.com";
        // Valor sin comillas: Jackson falla INCLUYENDO el token en su mensaje
        String cuerpo = "{\"email\": " + email + ", \"password\": \"secreto123\"}";

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        request.setContentType("application/json");
        request.setContent(cuerpo.getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        Logger logger = (Logger) LoggerFactory.getLogger(AccountRateLimitFilter.class);
        Level nivelAnterior = logger.getLevel();
        ListAppender<ILoggingEvent> registro = new ListAppender<>();
        registro.start();
        logger.setLevel(Level.DEBUG);
        logger.addAppender(registro);
        try {
            filtro().doFilter(request, response, chain);

            assertThat(response.getStatus()).isEqualTo(400);
            verifyNoInteractions(chain);
            assertThat(registro.list)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .isNotEmpty()
                    .anySatisfy(mensaje -> assertThat(mensaje).contains("JSON ilegible"))
                    .anySatisfy(mensaje -> assertThat(mensaje).contains("StreamReadException"))
                    .anySatisfy(mensaje -> assertThat(mensaje)
                            .as("ubicación línea/columna sin contenido del cuerpo")
                            .contains("línea").contains("columna"))
                    .allSatisfy(mensaje -> assertThat(mensaje)
                            .doesNotContain(email)
                            .doesNotContain(local));
        } finally {
            logger.detachAppender(registro);
            logger.setLevel(nivelAnterior);
        }
    }

    private static AccountRateLimitFilter filtro() {
        LoginProteccionProperties properties = new LoginProteccionProperties(true, 5,
                Duration.ofMinutes(2), 2, Duration.ofMinutes(10), Duration.ofMinutes(30), 100);
        return new AccountRateLimitFilter(new IntentosLogin(properties), properties,
                new ObjectMapper());
    }
}
