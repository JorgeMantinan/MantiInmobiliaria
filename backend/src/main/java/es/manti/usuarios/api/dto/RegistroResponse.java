package es.manti.usuarios.api.dto;

/**
 * Respuesta del registro de usuarios: SIEMPRE la misma, exista o no el email
 * (anti-enumeración, deuda técnica #4) — por eso no lleva tokens ni datos de
 * la cuenta.
 *
 * @param mensaje aviso genérico para el solicitante
 */
public record RegistroResponse(String mensaje) {
}
