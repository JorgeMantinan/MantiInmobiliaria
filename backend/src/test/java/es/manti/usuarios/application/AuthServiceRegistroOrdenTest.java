package es.manti.usuarios.application;

import es.manti.usuarios.domain.PasswordComprometidoPort;
import es.manti.usuarios.domain.UsuarioRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

/**
 * Deuda #4 — invariante de timing del registro: en el camino de email
 * duplicado el {@code encode} BCrypt corre ANTES de la comprobación
 * {@code existsByEmail}, de modo que ambos caminos pagan el mismo coste de
 * CPU. El orden sólo estaba escrito en el javadoc de
 * {@link AuthService#registrar}; aquí se fija como test: si alguien mueve el
 * {@code exists} por encima del {@code encode}, éste falla.
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceRegistroOrdenTest {

    @Mock
    private UsuarioRepository usuarios;

    @Mock
    private RefreshTokenService refreshTokens;

    @Mock
    private JwtService jwtService;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private CuentaGoogleService cuentaGoogle;

    @Mock
    private PasswordComprometidoPort passwordComprometido;

    @Mock
    private TransactionTemplate transaccion;

    @Test
    void registrar_conEmailDuplicado_cifraLaPasswordAntesDeComprobarExistencia() {
        when(passwordComprometido.estaComprometido(anyString())).thenReturn(false);
        when(usuarios.existsByEmail("ana@example.com")).thenReturn(true);

        AuthService service = new AuthService(usuarios, refreshTokens, jwtService,
                passwordEncoder, cuentaGoogle, passwordComprometido, transaccion);
        // Email sin normalizar a propósito: el servicio debe comparar en minúsculas.
        service.registrar(new RegistroCommand("Ana Test", "Ana@Example.com", "secreto123"));

        InOrder orden = inOrder(passwordEncoder, usuarios);
        orden.verify(passwordEncoder).encode("secreto123");
        orden.verify(usuarios).existsByEmail("ana@example.com");
    }
}
