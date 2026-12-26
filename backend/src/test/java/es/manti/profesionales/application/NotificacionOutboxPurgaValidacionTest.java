package es.manti.profesionales.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Fail-fast de {@code manti.purgas.outbox-dias} (revisión seguridad PR #165):
 * un typo por variable de entorno debe reventar el arranque, no dejar la
 * retención de PII del outbox sin purgar en silencio (o, peor, reventar el
 * DELETE a mitad de madrugada con un entero desbordado).
 *
 * <p>Mismo patrón que {@code AuthPropertiesValidacionTest},
 * {@code LoginProteccionPropertiesValidacionTest} y
 * {@code PasswordResetPropertiesValidacionTest}: construcción a pelo, sin
 * contexto Spring.</p>
 */
class NotificacionOutboxPurgaValidacionTest {

    /** El repositorio va a {@code null}: el guard salta antes de usarlo. */
    private static NotificacionOutboxPurgaService servicio(int diasRetencion) {
        return new NotificacionOutboxPurgaService(null, diasRetencion);
    }

    @Test
    void retencionDeTreintaDias_esValida() {
        assertThatCode(() -> servicio(30)).doesNotThrowAnyException();
    }

    @Test
    void retencionDeUnDia_esElLimiteInferiorValido() {
        assertThatCode(() -> servicio(1)).doesNotThrowAnyException();
    }

    @Test
    void retencionDe3650Dias_esElTopeValido() {
        assertThatCode(() -> servicio(NotificacionOutboxPurgaService.MAX_DIAS_RETENCION))
                .doesNotThrowAnyException();
    }

    @Test
    void retencionCero_lanza() {
        assertThatThrownBy(() -> servicio(0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("outbox-dias");
    }

    @Test
    void retencionNegativa_lanza() {
        assertThatThrownBy(() -> servicio(-5))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("outbox-dias");
    }

    /** Techo anti-overflow: :dias * 2 se calcula en make_interval como entero. */
    @Test
    void retencionPorEncimaDe3650Dias_lanza() {
        assertThatThrownBy(() -> servicio(3651))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("outbox-dias");
    }
}
