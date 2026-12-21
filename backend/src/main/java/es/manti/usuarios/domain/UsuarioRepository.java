package es.manti.usuarios.domain;

import java.util.Optional;

/**
 * Puerto de persistencia de usuarios. Implementado en infra por Spring Data JPA.
 */
public interface UsuarioRepository {

    Optional<Usuario> findByEmail(String email);

    Optional<Usuario> findByGoogleId(String googleId);

    Optional<Usuario> findById(Long id);

    /**
     * Misma lectura que {@link #findById} pero bloqueando la fila
     * ({@code SELECT ... FOR UPDATE}, issue #66): sólo dentro de una
     * transacción de escritura. Serializa escrituras concurrentes sobre el
     * mismo usuario (p. ej. dos peticiones de {@code forgot} a la vez).
     */
    Optional<Usuario> buscarConBloqueoPorId(Long id);

    boolean existsByEmail(String email);

    Usuario save(Usuario usuario);
}
