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
 */
@SpringBootTest(properties = {
        "auth.password-reset.sync=false",
        "manti.notificaciones.enabled=true"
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
        // Llena el executor HASTA que rechace (2 hilos + 100 de cola, pero el
        // estado exacto depende de tareas previas del contexto compartido y de
        // cuándo despiertan los hilos): se rellena hasta el rechazo y ese es
        // el estado que se quiere probar. Las tareas bloqueadas no terminan
        // hasta el @AfterEach.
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
                .andExpect(status().isCreated());
    }
}
