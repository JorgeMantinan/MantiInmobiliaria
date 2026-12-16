package es.manti.usuarios.infra.adapter;

import es.manti.usuarios.domain.RefreshToken;
import es.manti.usuarios.domain.RefreshTokenRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Adaptador JPA del puerto {@link RefreshTokenRepository}. */
@Repository
@RequiredArgsConstructor
public class RefreshTokenRepositoryAdapter implements RefreshTokenRepository {

    private final RefreshTokenJpaRepository jpaRepository;

    @Override
    public Optional<RefreshToken> findByTokenHash(String tokenHash) {
        return jpaRepository.findByTokenHash(tokenHash);
    }

    @Override
    public RefreshToken save(RefreshToken refreshToken) {
        return jpaRepository.save(refreshToken);
    }

    @Override
    public boolean existeTokenActivoDeFamilia(Long usuarioId, UUID familia, Instant creadoDesde) {
        return jpaRepository.existsByUsuarioIdAndFamilyIdAndRevokedFalseAndCreatedAtAfter(usuarioId,
                familia, creadoDesde);
    }

    /**
     * REQUIRES_NEW: la revocación de familia debe persistir aunque la
     * transacción que detectó el reuso haga rollback (validarYRotar lanza
     * TokenInvalidoException inmediatamente después, lo que cancelaría una
     * transacción compartida y dejaría la sesión abierta).
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long revokeAllFromUsuario(Long usuarioId) {
        return jpaRepository.revocarTodosDeUsuario(usuarioId);
    }

    /**
     * Purga de expirados (issue #8). La transacción de escritura la abre el
     * servicio ({@code RefreshTokenPurgaService.purgar}); aquí sólo se
     * delega, igual que en el resto de métodos de lectura/escritura simples.
     */
    @Override
    public int purgarExpirados(int diasRetencion) {
        return jpaRepository.purgarExpirados(diasRetencion);
    }
}
