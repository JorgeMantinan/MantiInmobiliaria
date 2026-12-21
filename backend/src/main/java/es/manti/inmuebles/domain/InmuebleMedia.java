package es.manti.inmuebles.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * Un elemento de la galería multimedia de un inmueble (foto o vídeo).
 *
 * <p>La FK es una columna simple ({@code inmueble_id}) y no una asociación
 * {@code @ManyToOne}: la galería se lee SIEMPRE completa por inmueble
 * ({@code ORDER BY orden}) y nunca necesita navegar hacia la entidad
 * {@link Inmueble}. El {@code ON DELETE CASCADE} de la migración V14 se
 * encarga del borrado en cascata.</p>
 *
 * <p>Sin {@code @Setter}: el estado sólo cambia por {@link #nuevo(...)} y
 * {@link #actualizar(Short, String)} (PATCH parcial del backoffice).</p>
 */
@Entity
@Table(name = "inmueble_media")
@Getter
@NoArgsConstructor
public class InmuebleMedia {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "inmueble_id", nullable = false)
    private Long inmuebleId;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo", nullable = false, length = 8)
    private TipoMedia tipo;

    /** Ruta pública servida por el frontend ({@code /media/inmuebles/<id>/...}). */
    @Column(name = "ruta", nullable = false, length = 300)
    private String ruta;

    /** Posición en la galería; UNIQUE con {@code inmueble_id} (migración V14). */
    @Column(name = "orden", nullable = false, columnDefinition = "smallint")
    private Short orden;

    @Column(name = "titulo", length = 120)
    private String titulo;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Factory de alta: el orden lo calcula el servicio (max + 1 o el pedido). */
    public static InmuebleMedia nuevo(Long inmuebleId, TipoMedia tipo, String ruta,
                                      Short orden, String titulo) {
        InmuebleMedia media = new InmuebleMedia();
        media.inmuebleId = inmuebleId;
        media.tipo = tipo;
        media.ruta = ruta;
        media.orden = orden;
        media.titulo = titulo;
        return media;
    }

    /** PATCH parcial: {@code null} = no tocar ese campo (el contrato no admite borrados). */
    public void actualizar(Short orden, String titulo) {
        if (orden != null) {
            this.orden = orden;
        }
        if (titulo != null) {
            this.titulo = titulo;
        }
    }
}
