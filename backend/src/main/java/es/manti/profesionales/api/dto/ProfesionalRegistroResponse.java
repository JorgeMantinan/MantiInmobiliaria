package es.manti.profesionales.api.dto;

/**
 * Respuesta del registro PÚBLICO de profesionales: SIEMPRE la misma, exista o
 * no el email (anti-enumeración, issue #46) — por eso no lleva id ni estado.
 *
 * @param mensaje aviso genérico para el solicitante
 */
public record ProfesionalRegistroResponse(String mensaje) {
}
