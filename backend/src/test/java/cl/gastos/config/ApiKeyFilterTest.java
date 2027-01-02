package cl.gastos.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class ApiKeyFilterTest {

    private static final String CLAVE = "clave-actual-de-prueba-123456";
    private static final String ANTERIOR = "clave-anterior-de-prueba-9876";

    /** Reloj que se puede adelantar a mano. */
    private static final class Reloj extends Clock {
        Instant ahora = Instant.parse("2026-11-18T12:00:00Z");
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId z) { return this; }
        @Override public Instant instant() { return ahora; }
    }

    private final Reloj reloj = new Reloj();
    /** Clave de otro usuario (2), registrada solo como hash, como en claves_usuario. */
    private static final String CLAVE_COMPANERO = "clave-del-companero-0123456789abcdef";
    private final ApiKeyFilter filtro = new ApiKeyFilter(CLAVE, ANTERIOR, new IntentosFallidos(reloj),
            h -> h.equals(ApiKeyFilter.sha256(CLAVE_COMPANERO)) ? java.util.Optional.of(2) : java.util.Optional.empty());

    private MockHttpServletResponse pedir(String metodo, String uri, String clave, String ip) throws Exception {
        var req = new MockHttpServletRequest(metodo, uri);
        req.setRemoteAddr(ip);
        if (clave != null) req.addHeader("X-API-Key", clave);
        var resp = new MockHttpServletResponse();
        filtro.doFilter(req, resp, new MockFilterChain());
        return resp;
    }

    @Test
    void healthEsLaUnicaRutaPublica() throws Exception {
        assertEquals(200, pedir("GET", "/health", null, "1.1.1.1").getStatus());
        assertEquals(200, pedir("HEAD", "/health", null, "1.1.1.1").getStatus());
        assertEquals(401, pedir("POST", "/health", null, "1.1.1.2").getStatus());
        assertEquals(401, pedir("GET", "/health;x=1", null, "1.1.1.3").getStatus());
        assertEquals(401, pedir("GET", "/%68ealth", null, "1.1.1.4").getStatus());
    }

    @Test
    void variantesDeRutaYaNoSaltanLaClave() throws Exception {
        for (String uri : new String[]{"/api/resumen", "/%61pi/resumen", "/api;x=1/resumen", "/API/resumen",
                "//api/resumen", "/health/../api/resumen", "/"}) {
            var r = pedir("GET", uri, null, "2.2.2.2-" + uri);
            assertEquals(401, r.getStatus(), uri);
            assertEquals("{\"error\":\"No autorizado\"}", r.getContentAsString());
        }
    }

    @Test
    void aceptaLaClaveActualYLaAnterior() throws Exception {
        assertEquals(200, pedir("GET", "/api/resumen", CLAVE, "3.3.3.3").getStatus());
        assertEquals(200, pedir("GET", "/api/resumen", ANTERIOR, "3.3.3.3").getStatus());
        assertEquals(401, pedir("GET", "/api/resumen", CLAVE + "x", "3.3.3.3").getStatus());
        assertEquals(401, pedir("GET", "/api/resumen", "", "3.3.3.3").getStatus());
    }

    @Test
    void bloqueaUnaIpTrasMuchosFallosYLaLiberaDespues() throws Exception {
        for (int i = 0; i < IntentosFallidos.MAX_FALLOS; i++) {
            assertEquals(401, pedir("GET", "/api/resumen", "mala", "4.4.4.4").getStatus());
        }
        // Bloqueada: ni siquiera se revisa la clave (también la correcta recibe 429)
        assertEquals(429, pedir("GET", "/api/resumen", CLAVE, "4.4.4.4").getStatus());
        // Otra IP no se ve afectada
        assertEquals(200, pedir("GET", "/api/resumen", CLAVE, "5.5.5.5").getStatus());

        reloj.ahora = reloj.ahora.plus(IntentosFallidos.VENTANA).plus(Duration.ofSeconds(1));
        assertEquals(200, pedir("GET", "/api/resumen", CLAVE, "4.4.4.4").getStatus());
    }

    @Test
    void usaLaUltimaIpDeXForwardedFor() {
        var req = new MockHttpServletRequest("GET", "/api/resumen");
        req.setRemoteAddr("10.0.0.1");
        assertEquals("10.0.0.1", ApiKeyFilter.ipCliente(req));
        req.addHeader("X-Forwarded-For", "6.6.6.6, 7.7.7.7");   // la primera la puede inventar el cliente
        assertEquals("7.7.7.7", ApiKeyFilter.ipCliente(req));
    }

    @Test
    void rechazaClavesCortasAlArrancar() {
        assertThrows(IllegalStateException.class, () -> new ApiKeyFilter("corta", "", new IntentosFallidos(reloj), h -> java.util.Optional.empty()));
        assertThrows(IllegalStateException.class, () -> new ApiKeyFilter(CLAVE, "corta", new IntentosFallidos(reloj), h -> java.util.Optional.empty()));
        assertDoesNotThrow(() -> new ApiKeyFilter(CLAVE, "  ", new IntentosFallidos(reloj), h -> java.util.Optional.empty()));
    }

    @Test
    void cadaClaveIdentificaASuUsuario() throws Exception {
        var req = new MockHttpServletRequest("GET", "/api/resumen");
        req.setRemoteAddr("8.8.8.8");
        req.addHeader("X-API-Key", CLAVE_COMPANERO);
        var resp = new MockHttpServletResponse();
        filtro.doFilter(req, resp, new MockFilterChain());
        assertEquals(200, resp.getStatus());
        assertEquals(2, req.getAttribute(ApiKeyFilter.USUARIO));

        var mia = new MockHttpServletRequest("GET", "/api/resumen");
        mia.setRemoteAddr("8.8.8.8");
        mia.addHeader("X-API-Key", CLAVE);
        filtro.doFilter(mia, new MockHttpServletResponse(), new MockFilterChain());
        assertEquals(1, mia.getAttribute(ApiKeyFilter.USUARIO));

        assertEquals(401, pedir("GET", "/api/resumen", CLAVE_COMPANERO + "x", "8.8.4.4").getStatus());
    }

    /** Una clave revocada en claves_usuario deja de servir como máximo a los 5 minutos (la caché vence). */
    @Test
    void laCacheDeClavesVenceYUnaClaveRevocadaDejaDeServir() throws Exception {
        var consultas = new java.util.concurrent.atomic.AtomicInteger();
        var revocada = new java.util.concurrent.atomic.AtomicBoolean(false);
        var f = new ApiKeyFilter(CLAVE, "", new IntentosFallidos(reloj), h -> {
            consultas.incrementAndGet();
            return !revocada.get() && h.equals(ApiKeyFilter.sha256(CLAVE_COMPANERO)) ? java.util.Optional.of(2) : java.util.Optional.empty();
        }, h -> false, reloj);
        assertEquals(java.util.Optional.of(2), f.usuarioDe(CLAVE_COMPANERO));
        assertEquals(java.util.Optional.of(2), f.usuarioDe(CLAVE_COMPANERO));
        assertEquals(1, consultas.get(), "la segunda vez sale de la caché, sin ir a la base de datos");

        revocada.set(true);
        reloj.ahora = reloj.ahora.plus(Duration.ofMinutes(4));
        assertEquals(java.util.Optional.of(2), f.usuarioDe(CLAVE_COMPANERO), "dentro de los 5 minutos sigue en caché");
        reloj.ahora = reloj.ahora.plus(Duration.ofMinutes(1));
        assertEquals(java.util.Optional.empty(), f.usuarioDe(CLAVE_COMPANERO), "a los 5 minutos se vuelve a consultar");
        assertEquals(2, consultas.get());
    }

    @Test
    void unaClaveDesconocidaNoQuedaEnCacheYLaDelDuenoNoConsultaLaBase() {
        var consultas = new java.util.concurrent.atomic.AtomicInteger();
        var f = new ApiKeyFilter(CLAVE, "", new IntentosFallidos(reloj), h -> { consultas.incrementAndGet(); return java.util.Optional.empty(); }, h -> false, reloj);
        assertEquals(java.util.Optional.of(1), f.usuarioDe(CLAVE));
        assertEquals(0, consultas.get());
        assertEquals(java.util.Optional.empty(), f.usuarioDe("desconocida-0123456789abcdef"));
        assertEquals(java.util.Optional.empty(), f.usuarioDe("desconocida-0123456789abcdef"));
        assertEquals(2, consultas.get(), "un rechazo no se guarda: cada intento se revisa");
        assertEquals(java.util.Optional.empty(), f.usuarioDe("x".repeat(201)), "claves enormes ni se buscan");
        assertEquals(2, consultas.get());
        assertEquals(java.util.Optional.empty(), f.usuarioDe("x".repeat(200)));
        assertEquals(3, consultas.get(), "una clave de 200 caracteres (el máximo) sí se busca");
    }

    @Test
    void largoMinimoDeLaClaveExacto() {
        assertDoesNotThrow(() -> new ApiKeyFilter("a".repeat(ApiKeyFilter.LARGO_MINIMO), "", new IntentosFallidos(reloj), h -> java.util.Optional.empty()));
        assertThrows(IllegalStateException.class, () -> new ApiKeyFilter("a".repeat(ApiKeyFilter.LARGO_MINIMO - 1), "", new IntentosFallidos(reloj), h -> java.util.Optional.empty()));
    }

    @Test
    void elBloqueoTerminaJustoAlCumplirseLaVentana() throws Exception {
        for (int i = 0; i < IntentosFallidos.MAX_FALLOS - 1; i++) pedir("GET", "/api/resumen", "mala", "9.9.9.9");
        assertEquals(200, pedir("GET", "/api/resumen", CLAVE, "9.9.9.9").getStatus(), "con un fallo menos del máximo no se bloquea");
        pedir("GET", "/api/resumen", "mala", "9.9.9.9");
        assertEquals(429, pedir("GET", "/api/resumen", CLAVE, "9.9.9.9").getStatus());
        reloj.ahora = reloj.ahora.plus(IntentosFallidos.VENTANA).minusMillis(1);
        assertEquals(429, pedir("GET", "/api/resumen", CLAVE, "9.9.9.9").getStatus());
        reloj.ahora = reloj.ahora.plusMillis(1);
        assertEquals(200, pedir("GET", "/api/resumen", CLAVE, "9.9.9.9").getStatus());
    }

    @Test
    void ipDeXForwardedForDemasiadoLargaSeIgnora() {
        var req = new MockHttpServletRequest("GET", "/api/resumen");
        req.setRemoteAddr("10.0.0.1");
        req.addHeader("X-Forwarded-For", "1.1.1.1, " + "a".repeat(64));
        assertEquals("a".repeat(64), ApiKeyFilter.ipCliente(req));
        var otra = new MockHttpServletRequest("GET", "/api/resumen");
        otra.setRemoteAddr("10.0.0.1");
        otra.addHeader("X-Forwarded-For", "a".repeat(65));
        assertEquals("10.0.0.1", ApiKeyFilter.ipCliente(otra));
    }
}
