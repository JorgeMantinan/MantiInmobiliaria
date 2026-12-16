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
import java.util.UUID;

/**
 * Refresh tokens opacos: emisión, validación con ROTACIÓN en cada uso y
 * revocación. En BD sólo se guarda el hash SHA-256; el valor en claro sólo
 * viaja en la cookie httpOnly. La fila anterior queda marcada como revocada,
 * lo que permite detectar reutilización (reuso ⇒ se revoca toda la sesión).
 *
 * <p><b>Ventana de gracia (issue #16, review de seguridad PR #137; acotada a
 * la familia en issue #145).</b> Dos pestañas que refrescan casi a la vez
 * presentan la misma cookie: la segunda vería el token que la primera acaba
 * de rotar y, sin más, revocaría la familia entera (logout total de TODOS los
 * dispositivos). La gracia exige tres cosas: que el token presentado fuera
 * rotado hace menos de {@code auth.jwt.refresh-grace-window} (15 s por
 * defecto, tope 60 s), que tenga {@code rotated_at} rellenado (sólo la
 * rotación lo hace) y que exista un <b>sucesor ACTIVO de la MISMA
 * {@code family_id} creado DESPUÉS de la rotación</b> — el token que esa
 * rotación emitió, porque cada rotación hereda la familia
 * ({@link #emitirEnFamilia}). Con eso, el reuso fuera de ventana sigue
 * revocando la familia, un logout/reset deja de perdonar el replay (sus
 * tokens revocados no tienen sucesor vivo) y un relogin rápido o un alta de
 * dispositivo posteriores —que nacen en OTRA familia— tampoco cuentan como
 * sucesor: el residuo documentado en el PR #137 queda cerrado (issue #145).</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private static final SecureRandom ALEATORIO = new SecureRandom();
    private static final int BYTES_TOKEN = 32;

    private final RefreshTokenRepository repository;
    private final AuthProperties properties;

    /** Emite un refresh token nuevo para una sesión NUEVA (familia propia, issue #145). */
    @Transactional
    public String emitir(Usuario usuario) {
        return emitirEnFamilia(usuario, UUID.randomUUID());
    }

    /**
     * Emite un refresh token <b>DENTRO de la familia</b> del token recién
     * rotado (issue #145): cada rotación hereda la {@code family_id} del
     * token que cae, de modo que la línea de rotación de una sesión queda
     * encadenada y la ventana de gracia sólo puede perdonar el reuso dentro
     * de ella. Un login/registro nuevo en cambio llama a {@link #emitir},
     * que abre familia distinta.
     *
     * @param usuario usuario dueño de la sesión
     * @param familia familia heredada del token rotado
     * @return el refresh token en claro (la cookie httpOnly)
     */
    @Transactional
    public String emitirEnFamilia(Usuario usuario, UUID familia) {
        String enClaro = generar();
        RefreshToken token = new RefreshToken();
        token.setTokenHash(sha256(enClaro));
        token.setUsuario(usuario);
        token.setFamilyId(familia);
        token.setExpiresAt(Instant.now().plus(properties.jwt().refreshTokenTtl()));
        token.setRevoked(false);
        repository.save(token);
        return enClaro;
    }

    /**
     * Valida el token presentado y lo rota: devuelve el usuario y la familia
     * de rotación a la que pertenece el token (para que la sesión que se emita
     * después la herede, issue #145) y deja el token anterior invalidado (la
     * siguiente petición emite uno nuevo con {@link #emitirEnFamilia}).
     *
     * <p>Un token recién rotado dentro de la ventana de gracia CON el
     * sucesor de la rotación todavía activo NO revoca la familia: se
     * devuelve el usuario igualmente y la petición emite una sesión nueva
     * (issue #16, multi-pestaña).</p>
     */
    @Transactional
    public RotacionRefresh validarYRotar(String tokenEnClaro) {
        RefreshToken token = repository.findByTokenHash(sha256(tokenEnClaro))
                .orElseThrow(TokenInvalidoException::new);
        if (token.isRevoked()) {
            if (enVentanaDeGracia(token)) {
                // Segunda pestaña: la rotación es de hace instantes y su
                // sucesor sigue vivo. Se perdona el reuso y se emite sesión
                // nueva SIN revocar la familia (issue #16).
                //
                // El tripwire de reuso (el warn de la rama de rechazo) queda
                // silenciado SÓLO durante la ventana: este warn lo mantiene
                // visible para la detección de abuso — el trade-off de la
                // gracia es perder la señal de reuso en el caso legítimo;
                // aquí se registra igualmente con usuario e instante de la
                // rotación (review de seguridad PR #137, Medio 2).
                log.warn("Reuso de refresh token perdonado por la ventana de gracia "
                                + "(usuario {}, token rotado en {}); se emite sesión nueva "
                                + "sin revocar la familia",
                        token.getUsuario().getId(), token.getRotatedAt());
                return new RotacionRefresh(token.getUsuario(), token.getFamilyId());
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
        return new RotacionRefresh(usuario, token.getFamilyId());
    }

    /**
     * ¿Corresponde perdonar el reuso de este token ya revocado?
     *
     * <p>Tres condiciones, todas obligatorias (issue #16; condición 3
     * acotada a la familia en issue #145):</p>
     * <ol>
     *   <li>fue revocado por ROTACIÓN ({@code rotated_at} no nulo) — un token
     *       de logout no tiene {@code rotated_at} y nunca entra en gracia;</li>
     *   <li>la rotación ocurrió hace menos de
     *       {@code auth.jwt.refresh-grace-window} (0 la desactiva);</li>
     *   <li>existe un sucesor <b>vivo de la MISMA familia creado DESPUÉS de
     *       la rotación</b> ({@code family_id} igual y {@code created_at >
     *       rotated_at}): el token que esa rotación emitió. Con todos los
     *       tokens de la sesión muertos (logout o reset sin relogin
     *       posterior) la gracia DENIEGA y el reuso se revoca como hasta
     *       ahora; una sesión de OTRO dispositivo tampoco sirve, ni anterior
     *       a la rotación ni el relogin posterior que abre familia nueva —
     *       con lo que el residuo del PR #137 (issue #145) desaparece.</li>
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
        // Sólo vale el sucesor vivo de la MISMA familia creado tras la
        // rotación (Medio 1 del PR #137 + issue #145): "cualquier token
        // activo del usuario" dejaba el replay abierto tras logout con otra
        // sesión viva, y "cualquier token activo creado tras rotated_at" lo
        // dejaba ante un relogin rápido (que nace en otra familia).
        return repository.existeTokenActivoDeFamilia(
                token.getUsuario().getId(), token.getFamilyId(), rotado);
    }

    /**
     * Invalida el token presentado (logout). No distingue token inexistente
     * de válido.
     *
     * <p><b>Sólo ese token</b>: el logout NO revoca la familia de refresh —
     * es una decisión de producto preexistente (cierre de sesión
     * por-dispositivo; las demás sesiones siguen vivas). La revocación
     * familiar queda reservada al reuso detectado fuera de ventana y al
     * reset de contraseña. Si el logout se hiciera familiar, habría que
     * revisar la ventana de gracia (issue #16).</p>
     */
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
