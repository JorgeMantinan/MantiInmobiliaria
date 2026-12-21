package es.manti.shared.config;

import es.manti.shared.error.PayloadTooLargeException;
import es.manti.shared.error.ProblemResponseWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Límite de tamaño del cuerpo de la petición (A04 — diseño inseguro), 256 KiB,
 * por DOS vías complementarias:
 *
 * <ol>
 *   <li><b>Declarado</b>: si la cabecera {@code Content-Length} supera el
 *       límite, se responde 413 (ProblemDetail {@code payload-too-large}) sin
 *       dejar que la petición siga por la cadena.</li>
 *   <li><b>Leído</b> — CIERRA EL HUECO CHUNKED: la petición se envuelve en
 *       {@link CuerpoContadoRequest}, cuyo stream <b>cuenta los bytes que se
 *       leen</b> y, al superar el límite, lanza
 *       {@link PayloadTooLargeException}, que {@code GlobalExceptionHandler}
 *       responde como el MISMO 413. Así también se limita un cuerpo que llega
 *       sin {@code Content-Length} (transfer-encoding chunked), que la vía 1
 *       no puede medir.</li>
 * </ol>
 *
 * <p><b>multipart fuera de la ruta de upload → 413 de raíz.</b> El parseo de
 * {@code getParts()} NO pasa por el stream contado de este filtro, así que un
 * {@code Content-Type: multipart/*} chunked (sin {@code Content-Length}) a
 * cualquier otra ruta — p. ej. una ruta {@code permitAll} — se bufferizaría
 * entero en el contenedor. Por eso SÓLO la ruta exenta de upload admite
 * multipart; el resto se rechaza con 413 antes de leer un solo byte.</p>
 *
 * <p><b>Única exención (issue #18): la ruta de subida de la galería</b>
 * {@code POST /api/v1/admin/inmuebles/<id>/media/upload}. Un vídeo de tour
 * pesa hasta 512 MB, así que esa ruta concreta se mide con su propio tope
 * ({@code manti.media.max-bytes}, inyectado desde SecurityConfig) en lugar del
 * genérico de 256 KiB. La exención es ESTRICTA: sólo ese patrón de ruta —
 * una ruta que se le parezca (doble barra, barra final, {@code ;params}, otro
 * segmento, ids no numéricos) cae fuera y, siendo multipart, recibe 413. La
 * validación del tamaño FINAL del archivo (también 512 MB) la hace además el
 * servicio de media, para que el techo exista aunque el cuerpo llegue chunked
 * sin {@code Content-Length}.</p>
 */
public class BodySizeLimitFilter extends OncePerRequestFilter {

    /** 256 KiB: cualquier payload real de la API queda muy por debajo. */
    public static final long MAXIMO_CUERPO_BYTES = 262_144L;

    /**
     * Motivo del 413 para un multipart fuera de la ruta de upload: no es un
     * problema de un número concreto, sino de que el parseo de partes no puede
     * contarse desde este filtro.
     */
    static final String MENSAJE_MULTIPART_NO_EXENTO =
            "multipart/form-data sólo se admite en la ruta de upload de la galería "
                    + "(en el resto de la API el cuerpo se limita a 256 KiB)";

    /**
     * Patrón de la ÚNICA ruta con tope amplio: subida de la galería (issue #18).
     * Sólo dígitos en el id — {@code /media/upload} con otro segmento NO está
     * exento.
     */
    private static final Pattern RUTA_SUBIDA_MEDIA =
            Pattern.compile("^/api/v1/admin/inmuebles/[0-9]+/media/upload$");

    /** Tope de la ruta de subida (512 MB por defecto), inyectado por SecurityConfig. */
    private final long maximoSubidaBytes;

    public BodySizeLimitFilter(long maximoSubidaBytes) {
        this.maximoSubidaBytes = maximoSubidaBytes;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        boolean subidaMedia = esSubidaMedia(request.getRequestURI());
        boolean multipart = esMultipart(request.getContentType());
        // Multipart FUERA de la ruta de upload: el parseo de partes no pasa por
        // el stream contado, así que se rechaza de raíz (con o sin Content-Length).
        if (multipart && !subidaMedia) {
            ProblemResponseWriter.write(response, HttpStatus.CONTENT_TOO_LARGE,
                    "payload-too-large", "Cuerpo demasiado grande",
                    MENSAJE_MULTIPART_NO_EXENTO,
                    request.getRequestURI());
            return;
        }
        // El techo amplio sólo aplica a la ruta de upload Y sólo si de hecho es
        // multipart: un JSON a esa ruta sigue cortado a 256 KiB (además, el
        // `consumes` del endpoint lo devuelve en 415 sin leer el cuerpo).
        long maximo = subidaMedia && multipart ? maximoSubidaBytes : MAXIMO_CUERPO_BYTES;
        String contentLength = request.getHeader(HttpHeaders.CONTENT_LENGTH);
        if (contentLength != null && excede(contentLength, maximo)) {
            ProblemResponseWriter.write(response, HttpStatus.CONTENT_TOO_LARGE,
                    "payload-too-large", "Cuerpo demasiado grande",
                    PayloadTooLargeException.mensajeDe(maximo),
                    request.getRequestURI());
            return;
        }
        filterChain.doFilter(new CuerpoContadoRequest(request, maximo), response);
    }

    /** ¿Es exactamente la ruta de subida de la galería? Fuera de ella, límite genérico. */
    static boolean esSubidaMedia(String requestUri) {
        return requestUri != null && RUTA_SUBIDA_MEDIA.matcher(requestUri).matches();
    }

    /** {@code multipart/...} sin distinguir mayúsculas (como hace el servlet). */
    static boolean esMultipart(String contentType) {
        return contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("multipart/");
    }

    private static boolean excede(String contentLength, long maximo) {
        try {
            return Long.parseLong(contentLength.trim()) > maximo;
        } catch (NumberFormatException e) {
            // Cabecera no numérica: se ignora aquí (Tomcat la rechaza antes).
            return false;
        }
    }

    /**
     * {@link HttpServletRequestWrapper} que envuelve el stream de entrada con
     * un contador de bytes: cualquier lector del cuerpo (Jackson en un
     * {@code @RequestBody}, el multipart resolver...) paga el conteo y recibe
     * {@link PayloadTooLargeException} al superar el límite de SU ruta.
     */
    private static final class CuerpoContadoRequest extends HttpServletRequestWrapper {

        private final long maximoBytes;

        private CuerpoContadoRequest(HttpServletRequest request, long maximoBytes) {
            super(request);
            this.maximoBytes = maximoBytes;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            ServletInputStream original = super.getInputStream();
            return new ServletInputStream() {

                private long contado;

                @Override
                public int read() throws IOException {
                    int byteLeido = original.read();
                    if (byteLeido != -1) {
                        contar(1);
                    }
                    return byteLeido;
                }

                @Override
                public int read(byte[] buf, int off, int len) throws IOException {
                    int leidos = original.read(buf, off, len);
                    if (leidos > 0) {
                        contar(leidos);
                    }
                    return leidos;
                }

                private void contar(int bytes) {
                    contado += bytes;
                    if (contado > maximoBytes) {
                        throw new PayloadTooLargeException(maximoBytes);
                    }
                }

                @Override
                public boolean isFinished() {
                    return original.isFinished();
                }

                @Override
                public boolean isReady() {
                    return original.isReady();
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                    original.setReadListener(readListener);
                }
            };
        }

        @Override
        public BufferedReader getReader() throws IOException {
            // El reader deriva del MISMO stream contado: no se escapa por aquí.
            String encoding = getCharacterEncoding();
            Charset charset = encoding == null
                    ? StandardCharsets.ISO_8859_1
                    : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }
    }
}
