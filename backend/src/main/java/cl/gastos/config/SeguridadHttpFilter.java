package cl.gastos.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Primer filtro de la cadena:
 * <ul>
 *   <li>Cabeceras de seguridad en todas las respuestas (también en los 401 y 429).</li>
 *   <li>Límite al tamaño del cuerpo: la API solo recibe JSON de pocos bytes. Tomcat limita los formularios,
 *       pero no el JSON.</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SeguridadHttpFilter extends OncePerRequestFilter {

    static final int MAX_CUERPO = 16 * 1024;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Strict-Transport-Security", "max-age=31536000");

        if (request.getContentLengthLong() > MAX_CUERPO) {
            RespuestaError.escribir(response, HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "Cuerpo demasiado grande");
            return;
        }
        // Sin Content-Length (chunked) el tamaño se controla mientras se lee
        chain.doFilter(request.getContentLengthLong() < 0 ? new CuerpoLimitado(request) : request, response);
    }

    /** Corta la lectura del cuerpo al pasar {@link #MAX_CUERPO} bytes (Jackson lo convierte en un 400). */
    private static final class CuerpoLimitado extends HttpServletRequestWrapper {
        CuerpoLimitado(HttpServletRequest request) {
            super(request);
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            ServletInputStream original = super.getInputStream();
            return new ServletInputStream() {
                private long leidos;

                private void contar(long n) throws IOException {
                    if (n > 0 && (leidos += n) > MAX_CUERPO) throw new IOException("Cuerpo demasiado grande");
                }

                @Override
                public int read() throws IOException {
                    int b = original.read();
                    if (b >= 0) contar(1);
                    return b;
                }

                @Override
                public int read(byte[] buf, int off, int len) throws IOException {
                    int n = original.read(buf, off, len);
                    contar(n);
                    return n;
                }

                @Override public boolean isFinished() { return original.isFinished(); }
                @Override public boolean isReady() { return original.isReady(); }
                @Override public void setReadListener(ReadListener l) { original.setReadListener(l); }
            };
        }

        @Override
        public java.io.BufferedReader getReader() throws IOException {
            return new java.io.BufferedReader(new java.io.InputStreamReader(getInputStream(),
                    getCharacterEncoding() != null ? getCharacterEncoding() : "UTF-8"));
        }
    }
}
