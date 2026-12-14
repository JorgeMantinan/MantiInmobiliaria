package es.manti.usuarios.application;

import es.manti.usuarios.domain.RefreshToken;
import es.manti.usuarios.domain.RefreshTokenRepository;
import es.manti.usuarios.domain.TokenInvalidoException;
import es.manti.usuarios.domain.Usuario;
import es.manti.usuarios.domain.UsuarioInactivoException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Refresh tokens opacos: emisión, validación con ROTACIÓN en cada uso y
 * revocación. En BD sólo se guarda el hash SHA-256; el valor en claro sólo
 * viaja en la cookie httpOnly. La fila anterior queda marcada como revocada,
 * lo que permite detectar reutilización (reuso ⇒ se revoca toda la sesión).
 *
 * <p><b>Ventana de gracia (issue #16).</b> Dos pestañas que refrescan casi a
 * la vez presentan la misma cookie: la segunda vería el token que la primera
 * acaba de rotar y, sin más, revocaría la familia entera (logout total de
 * TODOS los dispositivos). Si el token presentado fue rotado hace menos de
 * {@code auth.jwt.refresh-grace-window} (15 s por defecto, tope 60 s) y la
 * sesión sigue viva, la segunda petición se acepta y recibe una sesión nueva
 * SIN tocar la familia. La revocación completa queda reservada para el reuso
 * fuera de ventana y para los tokens revocados por logout o reset, que nunca
 * entran en gracia (no fueron rotados o ya no queda ningún token activo).</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private static final SecureRandom ALEATORIO = new SecureRandom();
    private static final int BYTES_TOKEN = 32;

    private final RefreshTokenRepository repository;
    private final AuthProperties properties;

    /** Emite un refresh token nuevo para el usuario. */
    @Transactional
    public String emitir(Usuario usuario) {
        String enClaro = generar();
        RefreshToken token = new RefreshToken();
        token.setTokenHash(sha256(enClaro));
        token.setUsuario(usuario);
        token.setExpiresAt(Instant.now().plus(properties.jwt().refreshTokenTtl()));
        token.setRevoked(false);
        repository.save(token);
        return enClaro;
    }

    /**
     * Valida el token presentado y lo rota: devuelve el usuario y deja el token
     * anterior invalidado (la siguiente petición emite uno nuevo con {@link #emitir}).
     *
     * <p>Un token recién rotado dentro de la ventana de gracia con la sesión
     * todavía viva NO revoca la familia: se devuelve el usuario igualmente y
     * la petición emite una sesión nueva (issue #16, multi-pestaña).</p>
     */
    @Transactional
    public Usuario validarYRotar(String tokenEnClaro) {
        RefreshToken token = repository.findByTokenHash(sha256(tokenEnClaro))
                .orElseThrow(TokenInvalidoException::new);
        if (token.isRevoked()) {
            if (enVentanaDeGracia(token)) {
                // Segunda pestaña: la rotación es de hace instantes y la
                // sesión sigue viva. Se perdona el reuso y se emite sesión
                // nueva SIN revocar la familia (issue #16).
                log.debug("Refresh en ventana de gracia para el usuario {}: la rotación es "
                                + "reciente y la sesión sigue viva; se emite sesión sin revocar",
                        token.getUsuario().getId());
                return token.getUsuario();
            }
            // Reutilización de un token ya rotado: posible robo, se cierra la
            // sesión completa. La revocación usa REQUIRES_NEW en el adaptador:
            // se persiste aunque esta transacción acabe en rollback por la
            // excepción que lanzamos justo después.
            Long usuarioId = token.getUsuario().getId();
            long revocados = repository.revokeAllFromUsuario(usuarioId);
            log.warn("Seguridad: reutilización de refresh token rotado detectada; "
                    + "sesión completa revocada para el usuario {} ({} tokens)", usuarioId, revocados);
            throw new TokenInvalidoException();
        }
        if (token.estaExpirado()) {
            throw new TokenInvalidoException();
        }
        Usuario usuario = token.getUsuario();
        if (!usuario.isActivo()) {
            throw new UsuarioInactivoException();
        }
        token.setRevoked(true);
        // Marca de ROTACIÓN (issue #16): el logout y el reset de contraseña
        // revocan sin rellenar rotated_at, y sólo la rotación tiene ventana
        // de gracia.
        token.setRotatedAt(Instant.now());
        repository.save(token);
        return usuario;
    }

    /**
     * ¿Corresponde perdonar el reuso de este token ya revocado?
     *
     * <p>Tres condiciones, todas obligatorias (issue #16):</p>
     * <ol>
     *   <li>fue revocado por ROTACIÓN ({@code rotated_at} no nulo) — un token
     *       de logout o de reset de contraseña nunca entra en gracia;</li>
     *   <li>la rotación ocurrió hace menos de
     *       {@code auth.jwt.refresh-grace-window} (0 la desactiva);</li>
     *   <li>la sesión sigue VIVA: queda algún token sin revocar — si sólo
     *       quedan tokens revocados (logout o reset completos), el reuso se
     *       revoca como hasta ahora.</li>
     * </ol>
     */
    private boolean enVentanaDeGracia(RefreshToken token) {
        Instant rotado = token.getRotatedAt();
        if (rotado == null) {
            return false;
        }
        Duration ventana = properties.jwt().refreshGraceWindow();
        if (ventana == null || ventana.isZero() || ventana.isNegative()) {
            return false;
        }
        if (Duration.between(rotado, Instant.now()).compareTo(ventana) > 0) {
            return false;
        }
        return repository.hayTokenActivoDe(token.getUsuario().getId());
    }

    /** Invalida el token presentado (logout). No distingue token inexistente de válido. */
    @Transactional
    public void revocar(String tokenEnClaro) {
        repository.findByTokenHash(sha256(tokenEnClaro)).ifPresent(token -> {
            token.setRevoked(true);
            repository.save(token);
        });
    }

    /**
     * Revoca TODA la familia de refresh tokens del usuario y devuelve el nº
     * de filas afectadas. Lo usa el restablecimiento de contraseña
     * (issue #57): al rotar el password, ninguna sesión emitida antes sigue
     * viva. La revocación vive en su propia transacción (REQUIRES_NEW en el
     * adaptador), así que persiste aunque la transacción del canje acabe en
     * rollback.
     *
     * @param usuarioId identificador del usuario
     * @return nº de refresh tokens revocados
     */
    public long revocarTodosDe(Long usuarioId) {
        return repository.revokeAllFromUsuario(usuarioId);
    }

    private static String generar() {
        byte[] bytes = new byte[BYTES_TOKEN];
        ALEATORIO.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String valor) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(valor.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
