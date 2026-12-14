package es.manti.usuarios.infra.adapter;

import es.manti.usuarios.domain.Usuario;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/** Repositorio Spring Data JPA de la tabla {@code usuarios}. */
public interface UsuarioJpaRepository extends JpaRepository<Usuario, Long> {

    Optional<Usuario> findByEmail(String email);

    Optional<Usuario> findByGoogleId(String googleId);

    boolean existsByEmail(String email);

    /**
     * SELECT ... FOR UPDATE de la fila del usuario (issue #66): serializa las
     * peticiones concurrentes de {@code forgot} para una misma cuenta, de modo
     * que el cooldown (un solo enlace vigente) se compruebe contra lo que la
     * petición ganadora ACABA de escribir. Sólo se usa dentro de una
     * transacción de escritura.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM Usuario u WHERE u.id = :id")
    Optional<Usuario> buscarConBloqueoPorId(@Param("id") Long id);
}
