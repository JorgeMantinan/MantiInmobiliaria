package es.manti.usuarios.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * Refresh token opaco guardado en BD. Sólo se persiste su hash SHA-256;
 * el token en claro sólo vive en la cookie httpOnly del cliente.
 * Rotación: cada uso crea una fila nueva y marca la anterior como revocada,
 * lo que además permite detectar reutilización de un token ya rotado.
 */
@Entity
@Table(name = "refresh_tokens")
@Getter
@Setter
@NoArgsConstructor
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked", nullable = false)
    private boolean revoked;

    /**
     * Instante en que la fila cayó por ROTACIÓN (issue #16). Sólo lo rellena
     * {@code RefreshTokenService.validarYRotar}; el logout y el reset de
     * contraseña revocan sin tocarlo, así que un token con {@code rotated_at}
     * es el candidato a la ventana de gracia y un {@code NULL} descarta
     * cualquier otra revocación.
     */
    @Column(name = "rotated_at")
    private Instant rotatedAt;

    /**
     * Familia de rotación (issue #145): agrupa los tokens de la MISMA línea
     * de rotación de una sesión. Nace en el login/registro (familia nueva) y
     * se HEREDA en cada rotación; la ventana de gracia sólo perdona el reuso
     * si el sucesor vivo es de la MISMA familia, de modo que un relogin o un
     * alta de dispositivo posteriores (familia distinta) ya no cuentan como
     * sucesor. Columna NOT NULL con default {@code gen_random_uuid()} en BD
     * (V16); el valor nunca sale de la API.
     */
    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public boolean estaExpirado() {
        return expiresAt.isBefore(Instant.now());
    }
}
