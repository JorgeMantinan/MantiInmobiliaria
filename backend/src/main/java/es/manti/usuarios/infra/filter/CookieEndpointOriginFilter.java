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
import java.util.Set;

/**
 * Defensa en profundidad (issue #56, review de seguridad PR #166): en los
 * endpoints con cookie de refresh ({@code /refresh} y {@code /logout}) el
 * header {@code Origin}, cuando viene, debe pertenecer a la allowlist CORS
 * (origen exacto o patrón ya validado y anclado en {@link CorsProperties});
 * cualquier otro origen recibe <b>403 ANTES</b> de procesar la petición.
 *
 * <p>Cubre lo que el filtro CORS no cubre: una petición "simple" no dispara
 * preflight y el navegador sólo oculta la respuesta, pero el servidor la
 * procesaría igual (y rotaría el refresh). La comparación es la MISMA del
 * filtro CORS ({@code CorsConfiguration#checkOrigin}) sobre la allowlist
 * validada, con lo que un origin reclamable por terceros
 * ({@code https://mantiinmobiliaria-evil.vercel.app}) no casa con el patrón
 * anclado {@code https://mantiinmobiliaria-*-manti.vercel.app} y queda fuera
 * aunque alguien evitara el preflight.</p>
 *
 * <p>Sin cabecera {@code Origin} (curl, móvil nativo) NO se valida nada: esos
 * clientes no envían cookies cross-site de forma automática y los tests/CLI
 * existentes siguen funcionando. El {@code Origin} literal {@code null}
 * (iframe sandbox) tampoco casa con la allowlist ⇒ 403.</p>
 */
public class CookieEndpointOriginFilter extends OncePerRequestFilter {

    private static final Set<String> ENDPOINTS_CON_COOKIE = Set.of(
            "/api/v1/auth/refresh",
            "/api/v1/auth/logout");

    private final CorsConfiguration allowlist;

    public CookieEndpointOriginFilter(CorsProperties propiedades) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(propiedades.origenesNormalizados());
        configuration.setAllowCredentials(true);
        this.allowlist = configuration;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !ENDPOINTS_CON_COOKIE.contains(AuthRequestPath.normalizar(request));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String origen = request.getHeader(HttpHeaders.ORIGIN);
        if (origen == null || origen.isBlank() || allowlist.checkOrigin(origen) != null) {
            filterChain.doFilter(request, response);
            return;
        }
        ProblemResponseWriter.write(response, HttpStatus.FORBIDDEN, "origen",
                "Origen no permitido",
                "El origen de la petición no está en la allowlist CORS",
                AuthRequestPath.normalizar(request));
    }
}
