package es.manti.usuarios.application;

import es.manti.shared.notificaciones.Emails;
import es.manti.usuarios.domain.CredencialesInvalidasException;
import es.manti.usuarios.domain.PasswordComprometidoException;
import es.manti.usuarios.domain.PasswordComprometidoPort;
import es.manti.usuarios.domain.Rol;
import es.manti.usuarios.domain.Usuario;
import es.manti.usuarios.domain.UsuarioInactivoException;
import es.manti.usuarios.domain.UsuarioNoEncontradoException;
import es.manti.usuarios.domain.UsuarioRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;

/**
 * Casos de uso de autenticación: registro, login email/password, rotación de
 * refresh token, logout y login con Google (vínculo de cuenta + código opaco).
 *
 * <p><b>BCrypt FUERA de la transacción (issue #24).</b> {@code matches} y
 * {@code encode} cuestan 60-150 ms de CPU (cost 10): si corren dentro de un
 * {@code @Transactional} retienen una de las 10 conexiones de Hikari todo ese
 * tiempo y 10 logins concurrentes saturan el pool (el listado público
 * responde 500). El flujo se parte en tres tramos:</p>
 * <ol>
 *   <li><b>lectura corta</b>: la llamada al repositorio abre su propia
 *       transacción de sólo lectura (SimpleJpaRepository) y la cierra al
 *       devolver;</li>
 *   <li><b>BCrypt sin transacción</b>: {@code encode}/{@code matches} corren
 *       con ninguna transacción activa (el hash dummy sigue garantizando el
 *       anti-timing);</li>
 *   <li><b>escritura en transacción NUEVA</b>: alta de usuario vía
 *       {@link TransactionTemplate} (registro) o emisión de la sesión vía
 *       {@link RefreshTokenService#emitir}, ya {@code @Transactional} (login).</li>
 * </ol>
 * <p>El comportamiento visible es idéntico: mismos códigos, mismos mensajes,
 * misma cookie y misma detección de reuso.</p>
 *
 * <p><b>Sesión revalidada (revisión del PR #54).</b> La emisión recarga al
 * usuario dentro de su transacción: no nace una sesión para una cuenta
 * desactivada en la ventana entre la lectura y el token, y el claim
 * {@code rol} del JWT es el de la fila fresca.</p>
 */
@Slf4j
@Service
public class AuthService {

    private final UsuarioRepository usuarios;
    private final RefreshTokenService refreshTokens;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;
    private final CuentaGoogleService cuentaGoogle;
    private final PasswordComprometidoPort passwordComprometido;

    /**
     * Transacción de escritura del registro: sólo el alta de usuario, y
     * NUNCA abierta mientras se calcula BCrypt. Sólo se usa fuera de
     * transacción, así que con la propagación por defecto ({@code REQUIRED})
     * siempre crea una nueva.
     */
    private final TransactionTemplate transaccion;

    /**
     * Constraint UNIQUE del email (migración V1) y SQLSTATE de
     * {@code unique_violation} (clase 23 de PostgreSQL), para reconocer la
     * carrera del alta sin confundirla con otras violaciones de integridad.
     */
    private static final String CONSTRAINT_EMAIL = "uq_usuarios_email";

    /** SQLSTATE {@code unique_violation}: idéntico venga de donde venga. */
    private static final String SQLSTATE_DUPLICADO = "23505";

    /**
     * Hash BCrypt de un password inexistente, precalculado UNA sola vez al
     * arrancar: un login con usuario inexistente (o cuenta sin password) paga
     * el mismo coste de CPU que uno real y es indistinguible en tiempo de
     * respuesta (evita la enumeración de emails por timing).
     *
     * <p>Nota: no tiene test unitario fiable — el timing de BCrypt es ruidoso
     * en CI y cualquier umbral daría falsos positivos; se cubre por inspección
     * y por los tests de mensaje genérico ({@code login_conUsuarioInexistente_...}).</p>
     */
    private final String passwordHashDummy;

    public AuthService(UsuarioRepository usuarios, RefreshTokenService refreshTokens,
                       JwtService jwtService, PasswordEncoder passwordEncoder,
                       CuentaGoogleService cuentaGoogle, PasswordComprometidoPort passwordComprometido,
                       TransactionTemplate transaccion) {
        this.usuarios = usuarios;
        this.refreshTokens = refreshTokens;
        this.jwtService = jwtService;
        this.passwordEncoder = passwordEncoder;
        this.cuentaGoogle = cuentaGoogle;
        this.passwordComprometido = passwordComprometido;
        this.transaccion = transaccion;
        this.passwordHashDummy = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /**
     * Registra un usuario email/password (caso de uso SIN sesión).
     *
     * <p><b>Anti-enumeración (deuda técnica #4).</b> Un email ya dado de alta
     * NO es un error: el alta se omite y el caso de uso termina normal, de
     * modo que el controller responde el MISMO 202 exista o no la cuenta y el
     * endpoint deja de ser un oráculo de emails (antes devolvía 409). El
     * patrón replica el del registro de profesionales (PR #133):</p>
     * <ol>
     *   <li>las validaciones de negocio (400, p.ej. contraseña pwned de
     *       HIBP) ocurren ANTES de mirar el email, para que un 400 tampoco
     *       dependa de si el email ya estaba registrado;</li>
     *   <li>el {@code encode} BCrypt corre ANTES de la comprobación de
     *       duplicado: los dos caminos pagan el mismo coste de CPU y son
     *       indistinguibles también por tiempo de respuesta;</li>
     *   <li>la carrera entre la comprobación y el INSERT se captura FUERA de
     *       la transacción y responde exactamente igual que un duplicado
     *       visto (por nombre de constraint o por SQLSTATE 23505).</li>
     * </ol>
     *
     * <p>SIN {@code @Transactional} en el método: el {@code encode} BCrypt
     * (60-150 ms de CPU) se calcula ANTES de abrir transacción; sólo el alta
     * entra en la transacción nueva ({@link TransactionTemplate}).</p>
     */
    public void registrar(RegistroCommand comando) {
        String email = normalizarEmail(comando.email());
        if (passwordComprometido.estaComprometido(comando.password())) {
            throw new PasswordComprometidoException();
        }
        String passwordHash = passwordEncoder.encode(comando.password());
        if (usuarios.existsByEmail(email)) {
            log.debug("Registro de usuario repetido: alta omitida ({})",
                    Emails.mascarar(email));
            return;
        }
        try {
            transaccion.executeWithoutResult(estado -> {
                Usuario usuario = new Usuario();
                usuario.setEmail(email);
                usuario.setNombre(comando.nombre().trim());
                usuario.setPasswordHash(passwordHash);
                usuario.setRol(Rol.USER);
                usuario.setActivo(true);
                // emailVerificado queda a false (default de la columna V5): una
                // cuenta local sin verificar NO acepta vínculo Google (guard en
                // Usuario.vincularGoogle). El flujo de verificación de email es un
                // follow-up documentado en el PR.
                usuarios.save(usuario);
            });
        } catch (DataIntegrityViolationException carrera) {
            if (!esEmailDuplicado(carrera)) {
                // Otra constraint (CHECK, FK...): NO es un duplicado, se
                // propaga y el advice global responde 409 genérico de
                // integridad — nunca un 409 de "email ya registrado".
                throw carrera;
            }
            // Otra petición ganó la ventana existsByEmail/INSERT: mismo
            // resultado que el duplicado normal, sin 409 distinguible.
            log.debug("Registro de usuario en carrera con alta existente ({})",
                    Emails.mascarar(email));
        }
    }

    /**
     * ¿El choque fue la UNIQUE del email (migración V1) y no otra constraint?
     * Por el nombre de la constraint O por el SQLSTATE 23505 recorriendo la
     * cadena de causas: el código de clase es estable aunque cambie el nombre.
     */
    private static boolean esEmailDuplicado(DataIntegrityViolationException carrera) {
        for (Throwable causa = carrera; causa != null; causa = causa.getCause()) {
            String mensaje = causa.getMessage();
            if (mensaje != null && mensaje.contains(CONSTRAINT_EMAIL)) {
                return true;
            }
            if (causa instanceof SQLException sql && SQLSTATE_DUPLICADO.equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Login email/password. El mismo mensaje genérico sirve para usuario
     * inexistente, password incorrecta y cuenta sin password (sin enumeración);
     * cuando no hay usuario se compara igualmente contra el hash dummy para
     * que el coste temporal sea idéntico (sin enumeración por timing).
     *
     * <p>SIN {@code @Transactional} en el método (issue #24): la lectura del
     * usuario cierra su transacción de sólo lectura al volver, {@code matches}
     * (BCrypt) corre con NINGUNA transacción activa y la sesión se emite
     * después en la transacción propia de
     * {@link RefreshTokenService#emitir}. Ninguna conexión de Hikari queda
     * retenida durante los 60-150 ms de CPU del hash.</p>
     */
    public AuthResult login(String email, String password) {
        Usuario usuario = usuarios.findByEmail(normalizarEmail(email)).orElse(null);
        if (usuario == null || usuario.getPasswordHash() == null) {
            passwordEncoder.matches(password, passwordHashDummy);
            throw new CredencialesInvalidasException();
        }
        if (!passwordEncoder.matches(password, usuario.getPasswordHash())) {
            throw new CredencialesInvalidasException();
        }
        if (!usuario.isActivo()) {
            throw new UsuarioInactivoException();
        }
        return emitirSesion(usuario);
    }

    /** Rota el refresh token presentado y emite la sesión nueva en SU familia. */
    @Transactional
    public AuthResult refrescar(String tokenEnClaro) {
        RotacionRefresh rotacion = refreshTokens.validarYRotar(tokenEnClaro);
        return emitirSesion(rotacion);
    }

    /** Invalida el refresh token presentado y no falla si era inexistente. */
    @Transactional
    public void logout(String tokenEnClaro) {
        if (tokenEnClaro != null && !tokenEnClaro.isBlank()) {
            refreshTokens.revocar(tokenEnClaro);
        }
    }

    public Usuario obtener(Long id) {
        return usuarios.findById(id).orElseThrow(UsuarioNoEncontradoException::new);
    }

    // ------------------------------------------------------------------
    // Google (OAuth2 + OIDC): la orquestación vive en CuentaGoogleService
    // ------------------------------------------------------------------

    /** Canjea el código de un solo uso de Google por la sesión completa (como login). */
    @Transactional
    public AuthResult canjearCodigoGoogle(String codigo) {
        return emitirSesion(cuentaGoogle.usuarioPorCodigo(codigo));
    }

    /**
     * Emite la sesión de un login o de un flujo Google: el refresh abre una
     * familia de rotación <b>NUEVA</b> (issue #145).
     */
    private AuthResult emitirSesion(Usuario usuario) {
        return emitirSesion(usuario, refreshTokens::emitir);
    }

    /**
     * Emite la sesión justo después de <b>rotar</b> el refresh presentado: el
     * token nuevo <b>hereda la familia</b> del token rotado (issue #145), así
     * la ventana de gracia sólo puede perdonar el reuso dentro de la propia
     * línea de rotación de la sesión.
     */
    private AuthResult emitirSesion(RotacionRefresh rotacion) {
        return emitirSesion(rotacion.usuario(),
                usuario -> refreshTokens.emitirEnFamilia(usuario, rotacion.familia()));
    }

    /**
     * Núcleo común de emisión de la sesión (access + refresh) dentro de su
     * transacción de escritura y con el usuario <b>releído de la BD</b>; el
     * refresh en claro lo produce la estrategia {@code emisionDeRefresh}
     * (familia nueva en un login, familia heredada tras una rotación).
     *
     * <p>Cierra la ventana TOCTOU entre la primera lectura del login y el
     * nacimiento del token: si la cuenta se desactiva (o se borra) en ese
     * intervalo no se emite sesión — se lanza
     * {@link UsuarioInactivoException} (401) o
     * {@link UsuarioNoEncontradoException} (404) — y el claim {@code rol} del
     * JWT sale siempre de la fila fresca, no de una copia ya cacheada.</p>
     *
     * <p>En refresh/canjear el usuario ya está gestionado en la transacción
     * en curso ({@code REQUIRED} la une), así que la relectura no cuesta SQL;
     * sólo el login paga un SELECT por clave primaria. Al entrar en
     * transacción aquí, {@link RefreshTokenService#emitir} se une a ella:
     * relectura, token y refresh se emiten de forma atómica.</p>
     */
    private AuthResult emitirSesion(Usuario usuario, Function<Usuario, String> emisionDeRefresh) {
        return transaccion.execute(estado -> {
            Usuario vigente = usuarios.findById(usuario.getId())
                    .orElseThrow(UsuarioNoEncontradoException::new);
            if (!vigente.isActivo()) {
                throw new UsuarioInactivoException();
            }
            String access = jwtService.crearAccessToken(vigente);
            String refresh = emisionDeRefresh.apply(vigente);
            return new AuthResult(access, jwtService.segundosDeExpiracion(), refresh, vigente);
        });
    }

    private static String normalizarEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
