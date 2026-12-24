package cl.gastos.service;

import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Nombre legible de un comercio a partir del texto del banco:
 * "PAYU UBER TRIP SANTIAGO CHL" → "Uber"; "SOTO Y FUENTES LIMIT SANTIAGO CHL" → "Soto y Fuentes".
 * Solo cambia lo que se MUESTRA: en la base de datos se guarda siempre el texto original.
 */
public final class NombreComercio {
    private NombreComercio() {}

    // Intermediarios de pago que el banco antepone al comercio real
    private static final Pattern PREFIJO = Pattern.compile(
            "^(PAYU|MERPAGO|MERCADOPAGO|MERCADO PAGO|PAYPAL|DL|SUMUP|GETNET|FLOW|PAYSCAN|TRANSBANK|WEBPAY|KLAP)\\s*\\*?\\s+");
    private static final Pattern PAIS = Pattern.compile("\\s+(CHL|CL|CHILE|USA|US)$");
    private static final Pattern CIUDAD = Pattern.compile("\\s+(SANTIAGO|LAS CONDES|PROVIDENCIA|VITACURA|NUNOA"
            + "|VITACURA|MAIPU|LA FLORIDA|PUENTE ALTO|ESTACION CENTRAL|RECOLETA|INDEPENDENCIA|QUILICURA|LO BARNECHEA"
            + "|MACUL|PENALOLEN|SAN MIGUEL|LA REINA|CERRILLOS|SAN FRANCISCO|VALPARAISO|VINA DEL MAR|CONCEPCION)$");
    private static final Pattern SOCIEDAD = Pattern.compile("\\s+(LIMIT|LIMITADA|LTDA|SPA|S\\.?A\\.?|EIRL)\\.?$");
    private static final Pattern RESTOS = Pattern.compile("[\\s*#]+\\d*$");

    /** Marcas conocidas (se busca el texto dentro del nombre limpio, en orden). */
    private static final Map<String, String> MARCAS = new LinkedHashMap<>();
    static {
        MARCAS.put("UBER EATS", "Uber Eats");
        MARCAS.put("UBER", "Uber");
        MARCAS.put("PEDIDOSYA", "PedidosYa");
        MARCAS.put("RAPPI", "Rappi");
        MARCAS.put("DIDI", "DiDi");
        MARCAS.put("CABIFY", "Cabify");
        MARCAS.put("JET SHR", "JET");
        MARCAS.put("SMART FIT", "Smart Fit");
        MARCAS.put("LIDER", "Líder");
        MARCAS.put("TOTTUS", "Tottus");
        MARCAS.put("JUMBO", "Jumbo");
        MARCAS.put("SANTA ISABEL", "Santa Isabel");
        MARCAS.put("UNIMARC", "Unimarc");
        MARCAS.put("SERVIPAG", "Servipag");
        MARCAS.put("NETFLIX", "Netflix");
        MARCAS.put("SPOTIFY", "Spotify");
        MARCAS.put("GOOGLE", "Google Play");   // compras en apps y juegos ("GOOGLE PLAY YOUTUBE", "DL GOOGLE YOUTUBE")
        MARCAS.put("ANTHROPIC", "Anthropic");
        MARCAS.put("MERCADOLIBRE", "Mercado Libre");
        MARCAS.put("MCDONALD", "McDonald's");
        MARCAS.put("STARBUCKS", "Starbucks");
        MARCAS.put("COPEC", "Copec");
    }

    private static final Set<String> MINUSCULAS = Set.of("y", "de", "del", "la", "las", "el", "los", "en");

    /** Nombre para mostrar. Las personas (ingresos y transferencias) solo se pasan a formato "Nombre Apellido". */
    public static String mostrar(String comercio, String tipo, String categoria) {
        if (comercio == null || comercio.isBlank()) return "Sin nombre";
        if ("ingreso".equals(tipo) || "pago_tarjeta".equals(tipo) || "traspaso".equals(tipo) || "Transferencias".equals(categoria)) return titulo(comercio.trim());

        String s = sinTildes(comercio).toUpperCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        for (int i = 0; i < 2; i++) s = PREFIJO.matcher(s).replaceFirst("");
        for (int i = 0; i < 3; i++) {   // "... LIMIT SANTIAGO CHL": se quitan de atrás hacia adelante
            s = PAIS.matcher(s).replaceFirst("");
            s = CIUDAD.matcher(s).replaceFirst("");
            s = SOCIEDAD.matcher(s).replaceFirst("");
            s = RESTOS.matcher(s).replaceFirst("");
        }
        for (Map.Entry<String, String> m : MARCAS.entrySet()) {
            if (s.contains(m.getKey())) return m.getValue();
        }
        // Siglas cortas de una palabra se dejan en mayúsculas ("CCU", "BCI")
        if (s.matches("[A-Z]{2,4}")) return s;
        String t = titulo(s.isBlank() ? comercio.trim() : s);
        return t.length() > 40 ? t.substring(0, 40).trim() : t;
    }

    private static String sinTildes(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    /** "SOTO Y FUENTES" → "Soto y Fuentes" (la primera palabra siempre con mayúscula). */
    static String titulo(String s) {
        String[] palabras = s.toLowerCase(Locale.forLanguageTag("es-CL")).split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < palabras.length; i++) {
            String p = palabras[i];
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(i > 0 && MINUSCULAS.contains(p) ? p : Character.toUpperCase(p.charAt(0)) + p.substring(1));
        }
        return sb.toString();
    }
}
