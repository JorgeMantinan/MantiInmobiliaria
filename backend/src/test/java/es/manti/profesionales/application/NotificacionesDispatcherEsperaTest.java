package es.manti.profesionales.application;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tope superior de la espera de cuota (issue #143): un Retry-After enorme
 * (p. ej. un día) no debe silenciar un canal hasta el reinicio.
 */
class NotificacionesDispatcherEsperaTest {

    @Test
    void limitarEspera_porEncimaDelTope_seLimitaASesentaMinutos() {
        assertThat(NotificacionesDispatcher.limitarEspera(Duration.ofHours(24)))
                .isEqualTo(Duration.ofMinutes(60));
        assertThat(NotificacionesDispatcher.limitarEspera(Duration.ofMinutes(61)))
                .isEqualTo(Duration.ofMinutes(60));
    }

    @Test
    void limitarEspera_porDebajoOIgualAlTope_seRespetaTalCual() {
        assertThat(NotificacionesDispatcher.limitarEspera(Duration.ofSeconds(30)))
                .isEqualTo(Duration.ofSeconds(30));
        assertThat(NotificacionesDispatcher.limitarEspera(Duration.ofMinutes(60)))
                .isEqualTo(Duration.ofMinutes(60));
    }
}
