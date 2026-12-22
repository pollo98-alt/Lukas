package cl.gastos.config;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Acepta DATABASE_URL en cualquiera de los formatos que muestra Supabase y la convierte al formato JDBC:
 * <ul>
 *   <li>jdbc:postgresql://host:5432/postgres?sslmode=require (se usa tal cual)</li>
 *   <li>postgresql://usuario:clave@host:5432/postgres (o postgres://)</li>
 *   <li>solo el host: aws-0-us-east-2.pooler.supabase.com</li>
 * </ul>
 * Si la URL trae usuario/clave y no están DATABASE_USER / DATABASE_PASSWORD, se usan los de la URL.
 */
public final class BaseDeDatosUrl {
    private BaseDeDatosUrl() {}

    public record Conexion(String jdbcUrl, String usuario, String clave) {}

    public static Conexion normalizar(String original) {
        if (original == null || original.isBlank()) return null;
        String url = original.trim().replaceAll("^[\"']+|[\"']+$", "").trim();

        if (url.startsWith("jdbc:")) return new Conexion(conSsl(url), null, null);

        if (!url.contains("://")) url = "postgresql://" + url;                       // solo el host
        url = url.replaceFirst("^postgres://", "postgresql://");

        URI uri = URI.create(url);
        String host = uri.getHost();
        if (host == null) throw new IllegalArgumentException("DATABASE_URL no tiene un host válido");
        int puerto = uri.getPort() > 0 ? uri.getPort() : 5432;
        String base = (uri.getPath() == null || uri.getPath().isBlank() || uri.getPath().equals("/"))
                ? "postgres" : uri.getPath().substring(1);

        String usuario = null, clave = null;
        if (uri.getRawUserInfo() != null) {
            String[] partes = uri.getRawUserInfo().split(":", 2);
            usuario = decodificar(partes[0]);
            if (partes.length > 1) clave = decodificar(partes[1]);
        }
        String jdbc = "jdbc:postgresql://" + host + ":" + puerto + "/" + base
                + (uri.getRawQuery() != null ? "?" + uri.getRawQuery() : "");
        return new Conexion(conSsl(jdbc), usuario, clave);
    }

    /** Supabase exige SSL: se agrega sslmode=require si falta. */
    private static String conSsl(String jdbc) {
        if (jdbc.contains("sslmode=")) return jdbc;
        return jdbc + (jdbc.contains("?") ? "&" : "?") + "sslmode=require";
    }

    private static String decodificar(String s) {
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }

    /** Propiedades de Spring a partir de las variables de entorno (se llama antes de arrancar). */
    public static Map<String, Object> propiedades(Map<String, String> env) {
        Map<String, Object> props = new LinkedHashMap<>();
        Conexion c = normalizar(env.get("DATABASE_URL"));
        if (c == null) return props;
        props.put("spring.datasource.url", c.jdbcUrl());
        if (blanco(env.get("DATABASE_USER")) && c.usuario() != null) props.put("spring.datasource.username", c.usuario());
        if (blanco(env.get("DATABASE_PASSWORD")) && c.clave() != null) props.put("spring.datasource.password", c.clave());
        return props;
    }

    private static boolean blanco(String s) {
        return s == null || s.isBlank();
    }
}
