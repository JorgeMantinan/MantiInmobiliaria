package es.manti.usuarios.infra.filter;

import es.manti.config.CorsProperties;
import es.manti.shared.error.ProblemResponseWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Set;

/**
 * Origen EXACTO en los endpoints con cookie de refresh (issue #56, review de
 * seguridad PR #166 — Fix A): {@code /api/v1/auth/refresh} y
 * {@code /api/v1/auth/logout} sólo aceptan un header {@code Origin} que sea
 * un origen EXACTO de la allowlist (en prod,
 * {@code https://mantiinmobiliaria.vercel.app}; en local el {@code localhost}
 * configurado). Cualquier origen de PATRÓN — aunque supere el CORS general —
 * recibe <b>403 ANTES</b> de procesar. Sin cabecera {@code Origin}
 * (curl, móvil nativo) no se valida nada.
 *
 * <p><b>Por qué sólo exactos</b>: un patrón, por muy anclado que esté, no
 * cierra el hueco del dominio por defecto de Vercel —
 * {@code <nombre-proyecto>.vercel.app} es único por PROYECTO, así que un
 * atacante que cree el proyecto {@code mantiinmobiliaria-evil-manti} obtiene
 * {@code mantiinmobiliaria-evil-manti.vercel.app}, estructuralmente idéntico a
 * un preview legítimo (prefijo ✓ + comodín ✓ + sufijo {@code -manti.vercel.app}
 * ✓). Ninguna forma de patrón lo cierra: sólo la allowlist exacta.</p>
 *
 * <p><b>Efecto funcional (intencionado, alineado con #56)</b>: los previews
 * del frontend pierden la capacidad de refrescar sesión — la sesión preview
 * dura sólo el TTL del access token — porque no deben mantener sesiones
 * autenticadas largas contra datos de producción hasta que el dueño haga
 * Neon branching + Deployment Protection (fase 2 del issue). El CORS con
 * patrón sigue permitiendo las lecturas públicas desde previews (GET de
 * inmuebles/mercado/gremios). Si algún día se necesita login en preview, la
 * vía es <b>Fix B</b>: vincular el refresh token al {@code Origin} de emisión
 * (opción futura, no implementada).</p>
 *
 * <p>La comparación es la del filtro CORS
 * ({@code CorsConfiguration#checkOrigin}) sobre la allowlist EXACTA; el
 * {@code Origin} literal {@code null} (iframe sandbox) tampoco casa ⇒ 403.</p>
 */
public class CookieEndpointOriginFilter extends OncePerRequestFilter {

    private static final Set<String> ENDPOINTS_CON_COOKIE = Set.of(
            "/api/v1/auth/refresh",
            "/api/v1/auth/logout");

    private final CorsConfiguration allowlistExacta;

    public CookieEndpointOriginFilter(CorsProperties propiedades) {
        CorsConfiguration configuration = new CorsConfiguration();
        List<String> exactos = propiedades.origenesExactos();
        configuration.setAllowedOrigins(exactos);
        configuration.setAllowCredentials(true);
        this.allowlistExacta = configuration;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !ENDPOINTS_CON_COOKIE.contains(AuthRequestPath.normalizar(request));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String origen = request.getHeader(HttpHeaders.ORIGIN);
        if (origen == null || origen.isBlank() || allowlistExacta.checkOrigin(origen) != null) {
            filterChain.doFilter(request, response);
            return;
        }
        ProblemResponseWriter.write(response, HttpStatus.FORBIDDEN, "origen",
                "Origen no permitido",
                "Sólo los orígenes exactos de la allowlist pueden refrescar sesión",
                AuthRequestPath.normalizar(request));
    }
}
