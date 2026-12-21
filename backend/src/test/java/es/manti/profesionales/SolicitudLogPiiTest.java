package es.manti.profesionales;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import es.manti.profesionales.application.SolicitudService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Issue #45 — el alta de una solicitud loguea el municipio del solicitante
 * (PII). El aviso conserva su valor de diagnóstico sólo con prefijo
 * ({@code Vi***}); el municipio completo jamás llega al log.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SolicitudLogPiiTest {

    private static final String MUNICIPIO = "Villadelfuego del Zújar";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void limpiarFixtures() {
        jdbc.update("DELETE FROM solicitudes WHERE municipio = ?", MUNICIPIO);
    }

    @Test
    void crearSolicitud_elLogNoContieneElMunicipioCompleto() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(SolicitudService.class);
        ListAppender<ILoggingEvent> registro = new ListAppender<>();
        registro.start();
        logger.addAppender(registro);
        try {
            mockMvc.perform(post("/api/v1/solicitudes")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "nombreContacto": "Usuario It",
                                      "emailContacto": "it-log-pii@example.com",
                                      "telefono": "600000000",
                                      "municipio": "%s",
                                      "descripcion": "Se ha roto la tubería del baño y hay una fuga.",
                                      "gremios": ["fontanero"]
                                    }
                                    """.formatted(MUNICIPIO)))
                    .andExpect(status().isCreated());

            assertThat(registro.list)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .isNotEmpty()
                    .anySatisfy(mensaje -> assertThat(mensaje).contains("Vi***"))
                    .allSatisfy(mensaje -> assertThat(mensaje).doesNotContain(MUNICIPIO));
        } finally {
            logger.detachAppender(registro);
        }
    }
}
