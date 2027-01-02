package cl.gastos.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Exige la cabecera X-API-Key en TODAS las rutas, salvo GET/HEAD /health (el ping de n8n) y POST /api/entrar
 * (entrar con Google: todavía no hay clave; lo protege el comprobante de Google y el mismo límite de intentos por IP).
 *
 * <p>Se define qué es público (lista de permitidas), no qué está protegido: así una ruta escrita de otra
 * forma ({@code /%61pi/...}, {@code /api;x=1/...}), que Spring igual enruta al controlador, nunca queda sin
 * protección. Antes el filtro solo miraba si la ruta empezaba por "/api/" y se podía saltar.
 *
 * <p>Acepta dos claves para rotar sin cortar la app: {@code API_KEY} y, mientras dura el cambio,
 * {@code API_KEY_ANTERIOR}. Tras varios intentos fallidos desde una IP responde 429 por un rato. En una casa todos salen
 * por la misma IP: por eso una clave ANULADA (el teléfono viejo de alguien) no cuenta como intento, y los fallos al
 * entrar con Google se cuentan aparte y solo bloquean esa ruta.
 *
 * <p>MULTIUSUARIO: la clave identifica a la persona. API_KEY / API_KEY_ANTERIOR (Render) son del usuario 1 (dueño);
 * las demás se buscan por su hash SHA-256 en la tabla claves_usuario (la clave en sí nunca se guarda). El usuario
 * queda en el atributo {@link #USUARIO} de la petición y todas las consultas filtran por él.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ApiKeyFilter extends OncePerRequestFilter {

    static final String CABECERA = "X-API-Key";
    /** Atributo de la petición con el id del usuario autenticado. */
    public static final String USUARIO = "usuarioId";
    public static final int DUENO = 1;
    static final String ENTRAR = "/api/entrar";
    private static final long CACHE_MS = 5 * 60_000;

    private record EnCache(int usuario, long vence) {}
    private final Map<String, EnCache> cache = new ConcurrentHashMap<>();
    private final Function<String, Optional<Integer>> buscarPorHash;
    private final Predicate<String> anulada;
    static final int LARGO_MINIMO = 16;

    private final List<byte[]> claves;
    private final IntentosFallidos intentos;
    private final Clock reloj;

    @Autowired
    public ApiKeyFilter(@Value("${app.api-key}") String apiKey,
                        @Value("${app.api-key-anterior:}") String apiKeyAnterior,
                        cl.gastos.repo.GastosRepository repo) {
        this(apiKey, apiKeyAnterior, new IntentosFallidos(Clock.systemUTC()), repo::usuarioPorHashApi, repo::claveAnulada,
                Clock.systemUTC());
    }

    ApiKeyFilter(String apiKey, String apiKeyAnterior, IntentosFallidos intentos,
                 Function<String, Optional<Integer>> buscarPorHash) {
        this(apiKey, apiKeyAnterior, intentos, buscarPorHash, h -> false, Clock.systemUTC());
    }

    /** reloj: el de la caché de claves (los tests lo adelantan para probar que una clave revocada deja de servir). */
    ApiKeyFilter(String apiKey, String apiKeyAnterior, IntentosFallidos intentos,
                 Function<String, Optional<Integer>> buscarPorHash, Predicate<String> anulada, Clock reloj) {
        this.reloj = reloj;
        this.buscarPorHash = buscarPorHash;
        this.anulada = anulada;
        this.claves = new ArrayList<>();
        this.claves.add(validar(apiKey, "API_KEY"));
        if (apiKeyAnterior != null && !apiKeyAnterior.isBlank()) {
            this.claves.add(validar(apiKeyAnterior, "API_KEY_ANTERIOR"));
        }
        this.intentos = intentos;
    }

    private static byte[] validar(String clave, String nombre) {
        if (clave == null || clave.strip().length() < LARGO_MINIMO) {
            throw new IllegalStateException(nombre + " debe tener al menos " + LARGO_MINIMO + " caracteres");
        }
        return clave.strip().getBytes(StandardCharsets.UTF_8);
    }

    /** Única ruta que no pasa por aquí. Se compara la URI cruda y exacta: cualquier variante exige clave. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String metodo = request.getMethod();
        return ("GET".equals(metodo) || "HEAD".equals(metodo)) && "/health".equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean entrando = "POST".equals(request.getMethod()) && ENTRAR.equals(request.getRequestURI());
        String origen = (entrando ? "entrar " : "") + ipCliente(request);
        if (intentos.bloqueada(origen)) {
            RespuestaError.escribir(response, 429, "Demasiados intentos fallidos, espera unos minutos");
            return;
        }
        if (entrando) {
            chain.doFilter(request, response);
            if (response.getStatus() == 401 || response.getStatus() == 403) intentos.registrar(origen);
            return;
        }
        String clave = request.getHeader(CABECERA);
        Optional<Integer> usuario = usuarioDe(clave);
        if (usuario.isEmpty()) {
            if (!fueAnulada(clave)) intentos.registrar(origen);
            RespuestaError.escribir(response, HttpServletResponse.SC_UNAUTHORIZED, "No autorizado");
            return;
        }
        request.setAttribute(USUARIO, usuario.get());
        chain.doFilter(request, response);
    }

    /** Usuario dueño de la clave: el de Render es el 1; las demás, por hash (con una caché corta). */
    Optional<Integer> usuarioDe(String recibida) {
        if (recibida == null || recibida.isBlank() || recibida.length() > 200) return Optional.empty();
        if (esValida(recibida)) return Optional.of(DUENO);
        String hash = sha256(recibida.strip());
        long ahora = reloj.millis();
        EnCache c = cache.get(hash);
        if (c != null && c.vence() > ahora) return Optional.of(c.usuario());
        Optional<Integer> u = buscarPorHash.apply(hash);
        u.ifPresentOrElse(id -> cache.put(hash, new EnCache(id, ahora + CACHE_MS)), () -> cache.remove(hash));
        if (cache.size() > 1000) cache.clear();
        return u;
    }

    private boolean fueAnulada(String recibida) {
        return recibida != null && !recibida.isBlank() && recibida.length() <= 200 && anulada.test(sha256(recibida.strip()));
    }

    /** Al anular las claves de alguien: que dejen de servir ahora, sin esperar a que venza la caché. */
    public void olvidar(int usuario) {
        cache.values().removeIf(c -> c.usuario() == usuario);
    }

    public static String sha256(String texto) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Compara con todas las claves en tiempo constante (sin cortar en la primera que coincide). */
    boolean esValida(String recibida) {
        if (recibida == null) return false;
        byte[] r = recibida.getBytes(StandardCharsets.UTF_8);
        boolean ok = false;
        for (byte[] clave : claves) {
            ok |= MessageDigest.isEqual(clave, r);
        }
        return ok;
    }

    /**
     * IP del cliente. Render agrega la IP real al final de X-Forwarded-For; los valores de la izquierda
     * los puede inventar el cliente, por eso se usa el último.
     */
    static String ipCliente(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            String[] partes = xff.split(",");
            String ultima = partes[partes.length - 1].strip();
            if (!ultima.isEmpty() && ultima.length() <= 64) return ultima;
        }
        return request.getRemoteAddr();
    }
}
