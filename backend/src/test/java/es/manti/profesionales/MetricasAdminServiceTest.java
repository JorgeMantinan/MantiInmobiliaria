package es.manti.profesionales;

import es.manti.profesionales.application.MetricasAdminService;
import es.manti.profesionales.application.MetricasResumen;
import es.manti.profesionales.domain.EstadoNotificacion;
import es.manti.profesionales.domain.EstadoSolicitud;
import es.manti.profesionales.domain.MetricasRepository;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unidad de {@link MetricasAdminService}: el mapa agrupado del puerto se
 * convierte en el resumen plano del contrato y los estados AUSENTES se leen
 * en 0 (un outbox sin filas FALLIDas no rompe la API).
 */
class MetricasAdminServiceTest {

    private final MetricasRepository metricas = mock(MetricasRepository.class);
    private final MetricasAdminService service = new MetricasAdminService(metricas);

    @Test
    void obtener_sinFilas_devuelveTodosLosConteosEnCero() {
        when(metricas.notificacionesPorEstado()).thenReturn(Map.of());
        when(metricas.solicitudesPorEstado()).thenReturn(Map.of());
        when(metricas.alertasActivas()).thenReturn(0L);
        when(metricas.inmueblesTotales()).thenReturn(0L);
        when(metricas.inmueblesEliminados()).thenReturn(0L);
        when(metricas.usuariosTotales()).thenReturn(0L);

        MetricasResumen resumen = service.obtener();

        assertThat(resumen.notificacionesPendientes()).isZero();
        assertThat(resumen.notificacionesEnviadas()).isZero();
        assertThat(resumen.notificacionesFallidas()).isZero();
        assertThat(resumen.solicitudesNuevas()).isZero();
        assertThat(resumen.solicitudesCerradas()).isZero();
        assertThat(resumen.alertasActivas()).isZero();
        assertThat(resumen.inmueblesTotales()).isZero();
        assertThat(resumen.inmueblesEliminados()).isZero();
        assertThat(resumen.usuariosTotales()).isZero();
        assertThat(resumen.generadoEn()).isNotNull();
    }

    @Test
    void obtener_conConteos_devuelveCadaEstadoEnSuCampoYLosAusentesEnCero() {
        // FALLIDA y NUEVA no están en los mapas: sin filas de ese estado.
        when(metricas.notificacionesPorEstado()).thenReturn(
                Map.of(EstadoNotificacion.PENDIENTE, 3L, EstadoNotificacion.ENVIADA, 5L));
        when(metricas.solicitudesPorEstado()).thenReturn(
                Map.of(EstadoSolicitud.CERRADA, 2L));
        when(metricas.alertasActivas()).thenReturn(7L);
        when(metricas.inmueblesTotales()).thenReturn(40L);
        when(metricas.inmueblesEliminados()).thenReturn(4L);
        when(metricas.usuariosTotales()).thenReturn(11L);

        MetricasResumen resumen = service.obtener();

        assertThat(resumen.notificacionesPendientes()).isEqualTo(3);
        assertThat(resumen.notificacionesEnviadas()).isEqualTo(5);
        assertThat(resumen.notificacionesFallidas()).isZero();
        assertThat(resumen.solicitudesNuevas()).isZero();
        assertThat(resumen.solicitudesCerradas()).isEqualTo(2);
        assertThat(resumen.alertasActivas()).isEqualTo(7);
        assertThat(resumen.inmueblesTotales()).isEqualTo(40);
        assertThat(resumen.inmueblesEliminados()).isEqualTo(4);
        assertThat(resumen.usuariosTotales()).isEqualTo(11);
    }
}
