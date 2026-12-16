package es.manti.profesionales.api.dto;

import java.time.Instant;
import java.util.List;

/**
 * Fila del backoffice de solicitudes (página OFFSET, issue #150).
 */
public record SolicitudAdminResponse(Long id, String nombreContacto, String emailContacto,
                                     String telefono, String municipio, String descripcion,
                                     String estado, List<String> gremios, Instant creadoEn) {
}
