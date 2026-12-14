package es.manti.profesionales.domain;

import java.util.Optional;

/**
 * Puerto de persistencia de las claves {@code Idempotency-Key} ya gastadas del
 * alta de solicitudes. La escritura ocurre en la MISMA transacción que la
 * solicitud (sin commit no hay clave, y sin clave no hay replay posible).
 */
public interface SolicitudIdempotenciaRepository {

    /** La clave gastada, o vacío si todavía no se ha usado. */
    Optional<SolicitudIdempotencia> porClave(String clave);

    SolicitudIdempotencia guardar(SolicitudIdempotencia registro);

    /**
     * Borra las claves gastadas hace más de {@code dias} días (barrido de
     * caducidad que promete el índice {@code idx_solicitudes_idempotencia_creado_en}
     * de la migración V4). El replay sólo tiene sentido mientras el cliente
     * pueda reintentar, y la solicitud original sigue existiendo igual.
     *
     * @return número de filas borradas
     */
    int purgarAntiguas(int dias);
}
