package es.manti.usuarios.application;

import es.manti.usuarios.domain.Usuario;

import java.util.UUID;

/**
 * Resultado de ROTAR un refresh token (issue #145): el usuario autenticado y
 * la <b>familia</b> de rotación a la que pertenece el token presentado. La
 * sesión que se emite a continuación debe heredar esa familia para que la
 * ventana de gracia sólo perdone el reuso dentro de la propia línea.
 *
 * @param usuario usuario dueño del token rotado
 * @param familia identificador de familia del token rotado (nunca nulo: la
 *                columna es NOT NULL desde V16)
 */
public record RotacionRefresh(Usuario usuario, UUID familia) {
}
