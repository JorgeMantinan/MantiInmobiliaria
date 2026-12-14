package es.manti.inmuebles;

import es.manti.inmuebles.application.AlertaBusquedaService;
import es.manti.inmuebles.domain.AlertaDatos;
import es.manti.inmuebles.domain.AlertaLimiteExcedidoException;
import es.manti.inmuebles.domain.EstadoInmueble;
import es.manti.inmuebles.domain.TipoInmueble;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * TOCTOU del techo de alertas (issue #98, punto 6a).
 *
 * <p>El alto hacía {@code count → insert} sin coordinación: dos peticiones
 * simultáneas leían el MISMO conteo y las DOS insertaban, superando el techo
 * de {@link AlertaBusquedaService#MAXIMO_POR_USUARIO}. La solución es un
 * {@code pg_advisory_xact_lock} por usuario tomado ANTES del conteo y
 * mantenido hasta el commit (ver {@code AlertaBusquedaRepository#bloquearLimiteDeUsuario}).</p>
 *
 * <p>Test de concurrencia REAL (no simulada): sólo una de las tres altas puede
 * ganar; sin el bloqueo las tres leen 49 y las tres se insertan.</p>
 */
@SpringBootTest
@ActiveProfiles("test")
class AlertaLimiteConcurrenciaTest {

    private static final int HILOS = 3;

    @Autowired
    private AlertaBusquedaService service;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void limpiarFixtures() {
        FixturesAlertas.limpiar(jdbc);
    }

    @Test
    void crear_conTresAltasSimultaneas_enElTecho_noSuperaElMaximo() throws Exception {
        String email = "it-alerta-techo-" + UUID.randomUUID() + "@example.com";
        long usuarioId = FixturesAlertas.usuario(jdbc, email);
        // 49 alertas de partida: la siguiente es la que llena el techo.
        for (int i = 1; i < AlertaBusquedaService.MAXIMO_POR_USUARIO; i++) {
            FixturesAlertas.alerta(jdbc, usuarioId, "previa-" + i, null, null, 0L);
        }

        CyclicBarrier listos = new CyclicBarrier(HILOS);
        ExecutorService pool = Executors.newFixedThreadPool(HILOS);
        List<String> resultados = new ArrayList<>();
        try {
            List<Future<String>> futuros = new ArrayList<>();
            for (int i = 0; i < HILOS; i++) {
                final String nombre = "carrera-" + i;
                futuros.add(pool.submit(() -> {
                    listos.await(10, TimeUnit.SECONDS);
                    try {
                        service.crear(usuarioId, datos(nombre));
                        return "creada";
                    } catch (AlertaLimiteExcedidoException limite) {
                        return "limite";
                    }
                }));
            }
            for (Future<String> futuro : futuros) {
                resultados.add(futuro.get(30, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }

        // Exactamente UNA gana; las otras dos ven el techo ya lleno.
        assertThat(resultados)
                .containsExactlyInAnyOrder("creada", "limite", "limite");

        Integer total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM alertas_busqueda WHERE usuario_id = ?",
                Integer.class, usuarioId);
        assertThat(total).isEqualTo(AlertaBusquedaService.MAXIMO_POR_USUARIO);
    }

    private static AlertaDatos datos(String nombre) {
        return new AlertaDatos(nombre, EstadoInmueble.VENTA, TipoInmueble.PISO,
                "Madrid", null, null, null, null);
    }
}
