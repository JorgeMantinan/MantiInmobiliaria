package es.manti.usuarios.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Puerto de persistencia de refresh tokens. Implementado en infra por Spring Data JPA.
 */
public interface RefreshTokenRepository {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    RefreshToken save(RefreshToken refreshToken);

    /**
     * Revoca todos los tokens vigentes de un usuario
     * (se usa al detectar reutilización de un token ya rotado).
     *
     * @return número de tokens revocados
     */
    long revokeAllFromUsuario(Long usuarioId);

    /**
     * ¿Existe un token SIN revocar de la MISMA familia de rotación creado
     * DESPUÉS de un instante (issues #16 y #145): el sucesor de la rotación.
     * Lo usa la ventana de gracia del refresh: con sólo "hay algún token
     * activo" bastaba una sesión de OTRO dispositivo para perdonar el replay;
     * con sólo "creado tras rotated_at" bastaba cualquier relogin posterior.
     * Acotado a la familia, sólo vale la propia línea de rotación.
     *
     * <p>Cubre el índice parcial {@code idx_refresh_tokens_usuario_activo}
     * (V12); el filtro de {@code created_at} se aplica sobre las filas del
     * índice.</p>
     *
     * @param usuarioId   identificador del usuario
     * @param familia     familia de rotación del token replayado
     * @param creadoDesde instante mínimo de creación (el {@code rotated_at} de la rotación)
     * @return true si la familia tiene un token activo creado después de ese instante
     */
    boolean existeTokenActivoDeFamilia(Long usuarioId, UUID familia, Instant creadoDesde);

    /**
     * Borra los refresh tokens expirados con más de {@code diasRetencion}
     * días: la tabla crece una fila por login/refresh y hay que purgarla
     * (issue #8). Sólo toca filas caducadas desde hace tanto tiempo, así que
     * conserva las recientes para auditar reuso y aprovecha el índice
     * {@code idx_refresh_tokens_expires_at}.
     *
     * @param diasRetencion días de retención tras la caducidad (30 en el job)
     * @return número de filas borradas
     */
    int purgarExpirados(int diasRetencion);
}
