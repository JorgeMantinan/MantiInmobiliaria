package es.manti.usuarios.infra.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * Executor propio del envío de enlaces de restablecimiento de contraseña
 * (issue #57, revisión del PR #64).
 *
 * <p>El 202 del endpoint no puede esperar a Brevo: con el envío en un
 * executor acotado la petición devuelve ya y la llamada externa (3 s/5 s de
 * timeout) corre en su hilo. Dos hilos fijos y cola de 100 bastan para el
 * volumen de una inmobiliaria.</p>
 *
 * <p><b>AbortPolicy, no CallerRuns (issue #66).</b> Con
 * {@link ThreadPoolExecutor.CallerRunsPolicy} una cola llena ejecutaba el
 * email EN el hilo de la petición — dentro del {@code afterCommit} del
 * propio {@code forgot}—: el 202 esperaría 3-5 s a Brevo y el tiempo de
 * respuesta volvería a distinguir "cuenta con enlace" de "cuenta sin
 * enlace" (reabre el oráculo de timing que el envío asíncrono cerró).
 * Con {@code AbortPolicy} la rechaza {@link RejectedExecutionException} y
 * {@link es.manti.usuarios.application.PasswordResetEmailSender} la absorbe
 * en su listener: responde 202 igualmente y retira el token recién creado
 * para que el usuario pueda reintentar (sin dejar el enlace huérfano). El
 * descarte es SIEMPRE visible en el log con un warn.</p>
 *
 * <p>El {@code initialize()} manual NO se llama: Spring inicializa el
 * executor al crear el bean ({@code InitializingBean}); una segunda
 * inicialización creaba un segundo pool huérfano (issue #66). La entrega de
 * tareas es {@code executor.execute(...)} directa desde el listener (ya no
 * hay {@code @Async} en el monolito, así que tampoco {@code @EnableAsync}).</p>
 */
@Configuration
public class PasswordResetAsyncConfig {

    /**
     * El nombre del bean (el del método) es el mismo que usa el constructor
     * de {@code es.manti.usuarios.application.PasswordResetEmailSender}
     * (resolución por nombre de parámetro): si se renombra uno hay que
     * renombrar el otro.
     */
    @Bean("passwordResetEmail")
    ThreadPoolTaskExecutor passwordResetEmail() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("reset-email-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        // Un email en vuelo al parar el proceso: esperar unos segundos a que
        // termine antes de cerrar el executor.
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(5);
        return executor;
    }
}
