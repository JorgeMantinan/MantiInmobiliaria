package es.manti.usuarios.api;

import es.manti.shared.notificaciones.EmailNotificadorPort;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cola del executor de restablecimiento LLENA (issue #66): con la
 * {@code AbortPolicy} del {@code PasswordResetAsyncConfig} la entrega
 * rechazada no puede romper el flujo ni reabrir el oráculo de timing — el
 * endpoint sigue respondiendo 202 y el token recién creado se retira para
 * que el usuario pueda reintentar en cuanto se libre la cola (sin él, el
 * cooldown lo bloquearía hasta el TTL de 15 min).
 *
 * <p>Llena la cola con 102 tareas bloqueadas (2 hilos + 100 de cola): la
 * siguiente entrega —la del listener AFTER_COMMIT— es rechazada.</p>
 *
 * <p><b>Contexto propio (issue #149, barrido de deuda técnica #8).</b> Esta
 * clase manipula el executor compartido a llenar, así que NO puede heredar el
 * contexto Spring (ni la cola, ni los hilos, ni el resto del estado) de
 * {@link PasswordResetAsyncEnvioTest}, con la que comparte anotaciones y,
 * por tanto, clave de caché de contextos de test. En CI el flakiness
 * correlacionaba al 100 % con la reutilización del contexto: al correr
 * después de {@code PasswordResetAsyncEnvioTest} el test fallaba
 * ({@code expected: 0 but was: 1} — la entrega del listener no era
 * rechazada y el token sobrevivía) y al arrancar contexto propio pasaba.
 * Bean mutable en juego: el {@link ThreadPoolTaskExecutor}
 * {@code passwordResetEmail} (cola acotada a 100 + 2 hilos), que esta clase
 * deja LLENO.</p>
 *
 * <p>El aislamiento es por <b>clave de contexto</b>: la property inocua
 * {@code manti.test.grupo} diferencia esta clase de
 * {@code PasswordResetAsyncEnvioTest}, así cada una recibe SU contexto
 * (creado una sola vez y cacheado). Sustituye al
 * {@code @DirtiesContext(BEFORE_CLASS)} original del fix de #149, que
 * vaciaba la caché y obligaba a RECREAR el contexto compartido en cada
 * corrida (~1,3 s extra y cero determinismo para la otra clase). Awaitility
 * no aplica aquí: todas las aserciones son síncronas tras el
 * {@code perform}; la carrera era de ESTADO heredado, no de temporización.</p>
 */
@SpringBootTest(properties = {
        "auth.password-reset.sync=false",
        "manti.notificaciones.enabled=true",
        "manti.test.grupo=password-reset-executor-lleno"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PasswordResetExecutorLlenoTest {

    private static final String FORGOT = "/api/v1/auth/password/forgot";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ThreadPoolTaskExecutor passwordResetEmail;

    @MockitoBean
    private EmailNotificadorPort correo;

    /** Liberador de las tareas bloqueadas; en el @AfterEach para no dejar hilos colgados. */
    private final CountDownLatch bloqueo = new CountDownLatch(1);

    @AfterEach
    void limpiar() {
        bloqueo.countDown();
        jdbc.update("DELETE FROM usuarios WHERE email LIKE 'it-%@example.com'");
    }

    @Test
    void forgot_conElExecutorLleno_devuelve202YRetiraElToken() throws Exception {
        // Llena el executor HASTA que rechace (2 hilos + 100 de cola): el
        // contexto es SIEMPRE propio y virgen (property manti.test.grupo,
        // issue #149), así que el estado inicial es determinista — el que se
        // quiere probar. Las tareas bloqueadas no terminan hasta el @AfterEach.
        int presentadas = 0;
        boolean lleno = false;
        while (!lleno && presentadas < 500) {
            try {
                passwordResetEmail.execute(() -> esperarAlLatch(bloqueo));
                presentadas++;
            } catch (RejectedExecutionException esperado) {
                lleno = true;
            }
        }
        assertThat(lleno).as("el executor debe llegar a rechazar tareas").isTrue();

        String email = "it-" + UUID.randomUUID() + "@example.com";
        registrar(email);

        mockMvc.perform(post(FORGOT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s"}
                                """.formatted(email)))
                .andExpect(status().isAccepted());

        // El token NO queda huérfano: se retira para poder reintentar ya.
        int tokens = jdbc.queryForObject("""
                SELECT COUNT(*) FROM password_reset_tokens t
                JOIN usuarios u ON u.id = t.usuario_id WHERE u.email = ?
                """, Integer.class, email);
        assertThat(tokens)
                .as("el token de un envío rechazado no debe sobrevivir (bloquearía el reintento)")
                .isZero();
        verify(correo, never()).enviar(anyString(), anyString(), anyString());
    }

    private static void esperarAlLatch(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrumpido) {
            Thread.currentThread().interrupt();
        }
    }

    private void registrar(String email) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Ana Test","email":"%s","password":"secreto123"}
                                """.formatted(email)))
                .andExpect(status().isAccepted());
    }
}
