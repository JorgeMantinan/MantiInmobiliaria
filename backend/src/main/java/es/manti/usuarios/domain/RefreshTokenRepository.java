package es.manti.usuarios.domain;

import java.time.Instant;
import java.util.Optional;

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
     * ¿Existe un token SIN revocar del usuario creado DESPUÉS de un instante
     * (issue #16, review de seguridad PR #137): el sucesor cronológico de una
     * rotación. Lo usa la ventana de gracia del refresh: con sólo "hay algún
     * token activo" bastaba una sesión de OTRO dispositivo (o un relogin
     * posterior) para perdonar el replay tras un logout/reset; exigiendo el
     * sucesor creado tras {@code rotated_at}, un token anterior a la rotación
     * no vale.
     *
     * <p>Cubre el índice parcial {@code idx_refresh_tokens_usuario_activo}
     * (V12); el filtro de {@code created_at} se aplica sobre las filas del
     * índice.</p>
     *
     * @param usuarioId  identificador del usuario
     * @param creadoDesde instante mínimo de creación (el {@code rotated_at} de la rotación)
     * @return true si hay un token activo creado después de ese instante
     */
    boolean existeTokenActivoCreadoDesde(Long usuarioId, Instant creadoDesde);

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
