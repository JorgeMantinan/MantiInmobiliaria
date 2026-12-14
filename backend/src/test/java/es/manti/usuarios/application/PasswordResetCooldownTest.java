package es.manti.usuarios.application;

import es.manti.usuarios.domain.PasswordComprometidoPort;
import es.manti.usuarios.domain.PasswordResetToken;
import es.manti.usuarios.domain.PasswordResetTokenRepository;
import es.manti.usuarios.domain.Usuario;
import es.manti.usuarios.domain.UsuarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Cooldown de {@code forgot} sin TOCTOU (issue #66): la comprobación de
 * enlace vigente que se hace DENTRO de la transacción, tras bloquear la fila
 * del usuario, es la que impide que una petición concurrente gane la carrera
 * y reenvíe el enlace.
 *
 * <p>La secuencia simula la carrera de verdad: la comprobación rápida
 * (fuera de transacción) devuelve "sin enlace", pero cuando la petición
 * entra en la transacción YA hay uno (lo acaba de emitir la petición
 * ganadora, que en producción retiene el bloqueo {@code FOR UPDATE} de la
 * fila del usuario).</p>
 */
@ExtendWith(MockitoExtension.class)
class PasswordResetCooldownTest {

    private static final Long USUARIO_ID = 7L;
    private static final String EMAIL = "ana@example.com";

    @Mock
    private UsuarioRepository usuarios;

    @Mock
    private PasswordResetTokenRepository tokens;

    @Mock
    private RefreshTokenService refreshTokens;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private PasswordResetEmailSender sender;

    @Mock
    private ApplicationEventPublisher eventos;

    @Mock
    private PasswordComprometidoPort passwordComprometido;

    @Mock
    private TransactionTemplate transaccion;

    @Mock
    private IntentosLogin intentosLogin;

    private PasswordResetService service;

    @BeforeEach
    void configurar() {
        PasswordResetProperties properties =
                new PasswordResetProperties(Duration.ofMinutes(15), "http://localhost:3000", true);
        service = new PasswordResetService(usuarios, tokens, refreshTokens, passwordEncoder,
                sender, eventos, properties, passwordComprometido, transaccion, intentosLogin);
        // La transacción de test ejecuta el callback en línea (sin BD).
        when(transaccion.execute(any())).thenAnswer(invocacion -> {
            TransactionCallback<?> callback = invocacion.getArgument(0);
            return callback.doInTransaction(null);
        });
    }

    @Test
    void solicitar_conEnlaceEmitidoEnCarrera_noCreaNiEnviaOtro() {
        Usuario usuario = usuario();
        when(usuarios.findByEmail(EMAIL)).thenReturn(Optional.of(usuario));
        // Rápida (fuera de TX): todavía no hay enlace → la petición entra en la TX.
        // Autoritativa (dentro de TX): la ganadora YA emitió → hay enlace vigente.
        when(tokens.existeVigentePara(eq(USUARIO_ID), any())).thenReturn(false, true);
        when(usuarios.buscarConBloqueoPorId(USUARIO_ID)).thenReturn(Optional.of(usuario));

        service.solicitar(EMAIL);

        // La comprobación autoritativa se hizo con la fila del usuario bloqueada…
        verify(usuarios).buscarConBloqueoPorId(USUARIO_ID);
        // …y el camino perdedor no borró el enlace ganador ni emitió otro.
        verify(tokens, never()).eliminarTodosDeUsuario(anyLong());
        verify(tokens, never()).save(any(PasswordResetToken.class));
        verify(sender, never()).enviar(anyString(), anyString());
    }

    @Test
    void solicitar_sinEnlaceVigente_creaElTokenYEnviaElEnlace() {
        Usuario usuario = usuario();
        when(usuarios.findByEmail(EMAIL)).thenReturn(Optional.of(usuario));
        when(tokens.existeVigentePara(eq(USUARIO_ID), any())).thenReturn(false);
        when(usuarios.buscarConBloqueoPorId(USUARIO_ID)).thenReturn(Optional.of(usuario));

        service.solicitar(EMAIL);

        verify(tokens).eliminarTodosDeUsuario(USUARIO_ID);
        verify(tokens).save(any(PasswordResetToken.class));
        // sync=true (perfil de test): el envío es en línea y verificable.
        verify(sender).enviar(eq(EMAIL), anyString());
    }

    private static Usuario usuario() {
        Usuario usuario = mock(Usuario.class);
        // lenient: qué getters se llegan a leer depende del camino (carrera vs emisión).
        lenient().when(usuario.getId()).thenReturn(USUARIO_ID);
        lenient().when(usuario.getEmail()).thenReturn(EMAIL);
        lenient().when(usuario.getPasswordHash()).thenReturn("$2a$10$hash-de-prueba");
        lenient().when(usuario.isActivo()).thenReturn(true);
        return usuario;
    }
}
