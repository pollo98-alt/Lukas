package cl.gastos.web;

import cl.gastos.model.Modelos.Categoria;
import cl.gastos.repo.GastosRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Pruebas con Tomcat real (no MockMvc): así se reproduce cómo Tomcat y Spring decodifican la ruta,
 * que es justo lo que permitía saltarse la API key con /%61pi/... o /api;x=1/...
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.api-key=" + SeguridadHttpTest.CLAVE,
        "app.api-key-anterior=",
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
})
class SeguridadHttpTest {

    static final String CLAVE = "clave-de-prueba-para-tests-0123456789";

    @LocalServerPort int puerto;
    @MockitoBean GastosRepository repo;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void datos() {
        when(repo.categorias(anyInt())).thenReturn(List.of(new Categoria("Supermercado", null, true)));
    }

    private HttpResponse<String> get(String ruta, String clave) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta)).GET();
        if (clave != null) b.header("X-API-Key", clave);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> enviar(String metodo, String ruta, String cuerpo) throws Exception {
        var req = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta))
                .header("X-API-Key", CLAVE).header("Content-Type", "application/json")
                .method(metodo, HttpRequest.BodyPublishers.ofString(cuerpo)).build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void elBypassDeRutaYaNoFunciona() throws Exception {
        for (String ruta : List.of("/api/categorias", "/%61pi/categorias", "/api;x=1/categorias",
                "/api/%63ategorias", "/api/categorias;x=1")) {
            assertEquals(401, get(ruta, null).statusCode(), ruta);
        }
        verify(repo, never()).categorias(anyInt());
    }

    @Test
    void conClaveResponde() throws Exception {
        var r = get("/api/categorias", CLAVE);
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("Supermercado"));
    }

    @Test
    void versionDeLaAppPideClaveYDevuelveLaUltima() throws Exception {
        assertEquals(401, get("/api/app/version", null).statusCode());
        when(repo.versionApp()).thenReturn(java.util.Optional.empty());
        assertEquals(204, get("/api/app/version", CLAVE).statusCode());
        when(repo.versionApp()).thenReturn(java.util.Optional.of(new cl.gastos.model.Modelos.VersionApp(25, "0.9.13",
                "https://x.supabase.co/storage/v1/object/public/app/Lukas-0.9.13.apk", "a".repeat(64), "Novedades")));
        var r = get("/api/app/version", CLAVE);
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("\"versionCode\":25") && r.body().contains("Lukas-0.9.13.apk"), r.body());
    }

    @Test
    void healthEsPublicoYLlevaCabecerasDeSeguridad() throws Exception {
        var r = get("/health", null);
        assertEquals(200, r.statusCode());
        assertEquals("nosniff", r.headers().firstValue("X-Content-Type-Options").orElse(""));
        assertEquals("no-store", r.headers().firstValue("Cache-Control").orElse(""));
        assertEquals("DENY", r.headers().firstValue("X-Frame-Options").orElse(""));
        // También en las respuestas de error
        assertEquals("nosniff", get("/api/categorias", null).headers().firstValue("X-Content-Type-Options").orElse(""));
    }

    @Test
    void unErrorInternoNoMuestraDetalles() throws Exception {
        when(repo.categorias(anyInt())).thenThrow(new IllegalStateException("password=secreto en jdbc:postgresql://host"));
        var r = get("/api/categorias", CLAVE);
        assertEquals(500, r.statusCode());
        assertEquals("{\"error\":\"Error interno\"}", r.body());
    }

    @Test
    void entradasInvalidasDan400SinDetalles() throws Exception {
        assertEquals(400, get("/api/resumen?mes=2026-13", CLAVE).statusCode());
        assertEquals(400, get("/api/resumen?mes=" + "9".repeat(50), CLAVE).statusCode());
        assertEquals(400, get("/api/historial?meses=abc", CLAVE).statusCode());
        assertEquals(400, get("/api/historial?meses=100", CLAVE).statusCode());

        var json = enviar("PATCH", "/api/transacciones/abc/categoria", "{\"categoria\":\"Supermercado\"}");
        assertEquals(400, json.statusCode());
        assertFalse(json.body().contains("NumberFormat"), json.body());

        assertEquals(400, enviar("PATCH", "/api/transacciones/1/categoria", "{no es json").statusCode());
        assertEquals(400, enviar("PATCH", "/api/transacciones/1/categoria", "{\"categoria\":\"Inventada\"}").statusCode());
        assertEquals(400, enviar("PATCH", "/api/transacciones/1/categoria",
                "{\"categoria\":\"" + "x".repeat(61) + "\"}").statusCode());
        assertEquals(400, enviar("PUT", "/api/categorias/Supermercado/presupuesto",
                "{\"presupuestoMensual\":-1}").statusCode());
        verify(repo, never()).actualizarCategoria(anyInt(), anyLong(), anyString());
        verify(repo, never()).aprenderCategoria(anyInt(), anyLong());
        verify(repo, never()).actualizarPresupuesto(anyInt(), anyString(), any());
    }

    @Test
    void cambioDeCategoriaValido() throws Exception {
        when(repo.actualizarCategoria(1, 7L, "Supermercado")).thenReturn(true);
        when(repo.aprenderCategoria(1, 7L)).thenReturn(new cl.gastos.model.Modelos.Aprendizaje("Supermercado", 3));
        var r = enviar("PATCH", "/api/transacciones/7/categoria", "{\"categoria\":\"Supermercado\"}");
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("\"aprendida\":\"Supermercado\"") && r.body().contains("\"corregidas\":3"), r.body());
        assertEquals(404, enviar("PATCH", "/api/transacciones/8/categoria", "{\"categoria\":\"Supermercado\"}").statusCode());
    }

    @Test
    void cuerpoDemasiadoGrandeDa413() throws Exception {
        String grande = "{\"categoria\":\"" + "x".repeat(20_000) + "\"}";
        assertEquals(413, enviar("PATCH", "/api/transacciones/1/categoria", grande).statusCode());
    }

    @Test
    void rutaDesconocidaConClaveDa404Json() throws Exception {
        var r = get("/api/no-existe", CLAVE);
        assertEquals(404, r.statusCode());
        assertEquals("{\"error\":\"No encontrado\"}", r.body());
    }

    @Test
    void corregirMontoValidaYGuarda() throws Exception {
        when(repo.corregirMonto(1, 7L, new java.math.BigDecimal("4500"))).thenReturn(true);
        assertEquals(200, enviar("PATCH", "/api/transacciones/7/monto", "{\"monto\":4500}").statusCode());
        assertEquals(404, enviar("PATCH", "/api/transacciones/8/monto", "{\"monto\":4500}").statusCode());
        for (String malo : new String[]{"{\"monto\":0}", "{\"monto\":-5}", "{\"monto\":1.234}", "{}", "{\"monto\":99999999999}"}) {
            assertEquals(400, enviar("PATCH", "/api/transacciones/7/monto", malo).statusCode(), malo);
        }
    }

    @Test
    void saldoSinConfigurarYConfigurado() throws Exception {
        when(repo.saldoBase(1)).thenReturn(java.util.Optional.empty());
        assertTrue(get("/api/saldo", CLAVE).body().contains("\"configurado\":false"));

        var desde = java.time.OffsetDateTime.parse("2026-11-21T12:00:00Z");
        when(repo.saldoBase(1)).thenReturn(java.util.Optional.of(new Object[]{new java.math.BigDecimal("100000"), desde}));
        when(repo.movimientosDesde(1, desde)).thenReturn(new java.math.BigDecimal[]{
                new java.math.BigDecimal("20000"), new java.math.BigDecimal("5500")});
        var r = get("/api/saldo", CLAVE);
        assertTrue(r.body().contains("\"saldo\":114500"), r.body());

        assertEquals(200, enviar("PUT", "/api/saldo", "{\"monto\":27125}").statusCode());
        verify(repo).fijarSaldo(1, new java.math.BigDecimal("27125"));
        assertEquals(400, enviar("PUT", "/api/saldo", "{}").statusCode());
    }

    /** OWASP API1 (BOLA): con la clave de otro usuario solo se ve y se toca lo de ese usuario. */
    @Test
    void cadaUsuarioSoloVeYCambiaLoSuyo() throws Exception {
        String claveCompanero = "clave-companero-para-tests-0123456789";
        when(repo.usuarioPorHashApi(cl.gastos.config.ApiKeyFilterAcceso.sha256(claveCompanero))).thenReturn(java.util.Optional.of(2));
        when(repo.categorias(2)).thenReturn(List.of(new Categoria("Supermercado", null, true)));

        assertEquals(200, get("/api/categorias", claveCompanero).statusCode());
        verify(repo).categorias(2);
        verify(repo, never()).categorias(1);

        // El movimiento 7 es del usuario 1: para el compañero "no existe"
        when(repo.actualizarCategoria(2, 7L, "Supermercado")).thenReturn(false);
        var req = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + "/api/transacciones/7/categoria"))
                .header("X-API-Key", claveCompanero).header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString("{\"categoria\":\"Supermercado\"}")).build();
        assertEquals(404, http.send(req, HttpResponse.BodyHandlers.ofString()).statusCode());
        verify(repo, never()).actualizarCategoria(eq(1), anyLong(), anyString());

        when(repo.saldoBase(2)).thenReturn(java.util.Optional.empty());
        assertTrue(get("/api/saldo", claveCompanero).body().contains("\"configurado\":false"));
        verify(repo, never()).saldoBase(1);
    }

    @Test
    void movimientoManualValidoInvalidoYRepetido() throws Exception {
        when(repo.agregarManual(eq(1), eq("gasto"), any(), eq("Feria"), eq("Supermercado"), any())).thenReturn(java.util.Optional.of(42L));
        var r = enviar("POST", "/api/transacciones", "{\"tipo\":\"gasto\",\"monto\":8500,\"comercio\":\" Feria \",\"categoria\":\"Supermercado\"}");
        assertEquals(201, r.statusCode(), r.body());
        assertTrue(r.body().contains("42"));
        // Ingreso: la categoría la pone el servidor
        when(repo.agregarManual(eq(1), eq("ingreso"), any(), anyString(), eq("Ingresos"), any())).thenReturn(java.util.Optional.of(43L));
        assertEquals(201, enviar("POST", "/api/transacciones", "{\"tipo\":\"ingreso\",\"monto\":10000,\"comercio\":\"Mamá\"}").statusCode());
        // Repetido (la base lo descartó): 409
        when(repo.agregarManual(eq(1), eq("gasto"), any(), eq("Repetido"), anyString(), any())).thenReturn(java.util.Optional.empty());
        assertEquals(409, enviar("POST", "/api/transacciones", "{\"tipo\":\"gasto\",\"monto\":100,\"comercio\":\"Repetido\",\"categoria\":\"Supermercado\"}").statusCode());
        // Inválidos: sin tocar la base
        for (String cuerpo : List.of(
                "{\"tipo\":\"robo\",\"monto\":100,\"comercio\":\"x\",\"categoria\":\"Supermercado\"}",
                "{\"tipo\":\"gasto\",\"monto\":-5,\"comercio\":\"x\",\"categoria\":\"Supermercado\"}",
                "{\"tipo\":\"gasto\",\"monto\":10.5,\"comercio\":\"x\",\"categoria\":\"Supermercado\"}",
                "{\"tipo\":\"gasto\",\"monto\":100,\"comercio\":\"  \",\"categoria\":\"Supermercado\"}",
                "{\"tipo\":\"gasto\",\"monto\":100,\"comercio\":\"x\",\"categoria\":\"Inventada\"}",
                "{\"tipo\":\"gasto\",\"monto\":100,\"comercio\":\"x\",\"categoria\":\"Supermercado\",\"fecha\":\"2099-01-01T00:00:00-03:00\"}")) {
            assertEquals(400, enviar("POST", "/api/transacciones", cuerpo).statusCode(), cuerpo);
        }
        verify(repo, never()).agregarManual(anyInt(), anyString(), any(), eq("x"), anyString(), any());
    }

    @Test
    void borrarSoloMovimientosPropios() throws Exception {
        when(repo.borrar(1, 5L)).thenReturn(true);
        assertEquals(204, enviar("DELETE", "/api/transacciones/5", "").statusCode());
        assertEquals(404, enviar("DELETE", "/api/transacciones/6", "").statusCode());
    }

    @Test
    void presupuestoValidaMontoCategoriaEIngresos() throws Exception {
        when(repo.actualizarPresupuesto(eq(1), eq("Supermercado"), any())).thenReturn(true);
        var r = enviar("PUT", "/api/categorias/Supermercado/presupuesto", "{\"presupuestoMensual\":150000}");
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("\"presupuestoMensual\":150000"), r.body());
        verify(repo).actualizarPresupuesto(1, "Supermercado", new java.math.BigDecimal("150000"));
        // Límites exactos: 0 y el máximo se aceptan; negativo o más del máximo, no
        assertEquals(200, enviar("PUT", "/api/categorias/Supermercado/presupuesto", "{\"presupuestoMensual\":0}").statusCode());
        assertEquals(200, enviar("PUT", "/api/categorias/Supermercado/presupuesto", "{\"presupuestoMensual\":1000000000}").statusCode());
        assertEquals(200, enviar("PUT", "/api/categorias/Supermercado/presupuesto", "{\"presupuestoMensual\":null}").statusCode());
        assertEquals(400, enviar("PUT", "/api/categorias/Supermercado/presupuesto", "{\"presupuestoMensual\":-1}").statusCode());
        assertEquals(400, enviar("PUT", "/api/categorias/Supermercado/presupuesto", "{\"presupuestoMensual\":1000000001}").statusCode());
        assertEquals(400, enviar("PUT", "/api/categorias/Ingresos/presupuesto", "{\"presupuestoMensual\":1000}").statusCode());
        assertEquals(404, enviar("PUT", "/api/categorias/Inventada/presupuesto", "{\"presupuestoMensual\":1000}").statusCode());
        verify(repo, never()).actualizarPresupuesto(anyInt(), eq("Ingresos"), any());
    }

    @Test
    void historialAceptaDe1A24Meses() throws Exception {
        when(repo.historial(anyInt(), any())).thenReturn(List.of());
        assertEquals(200, get("/api/historial?meses=1", CLAVE).statusCode());
        var r = get("/api/historial?meses=24&mes=2026-11", CLAVE);
        assertEquals(200, r.statusCode());
        assertEquals(24, r.body().split("\"mes\"").length - 1, "rellena los 24 meses aunque no haya datos");
        assertTrue(r.body().startsWith("[{\"mes\":\"2024-12\""), r.body());
        assertEquals(400, get("/api/historial?meses=0", CLAVE).statusCode());
        assertEquals(400, get("/api/historial?meses=25", CLAVE).statusCode());
        assertEquals(400, get("/api/historial?mes=2026-1", CLAVE).statusCode());
        assertEquals(400, get("/api/historial?mes=2026-13", CLAVE).statusCode());
    }

    @Test
    void montosEnElLimiteExacto() throws Exception {
        when(repo.corregirMonto(eq(1), eq(7L), any())).thenReturn(true);
        assertEquals(200, enviar("PATCH", "/api/transacciones/7/monto", "{\"monto\":10000000000}").statusCode());
        assertEquals(400, enviar("PATCH", "/api/transacciones/7/monto", "{\"monto\":10000000001}").statusCode());
        assertEquals(200, enviar("PATCH", "/api/transacciones/7/monto", "{\"monto\":1.25}").statusCode());
        var r = enviar("PATCH", "/api/transacciones/7/monto", "{\"monto\":4500}");
        assertTrue(r.body().contains("\"monto\":4500"), r.body());
        // Saldo: puede ser negativo (sobregiro) hasta el mismo límite
        when(repo.saldoBase(1)).thenReturn(java.util.Optional.empty());
        assertEquals(200, enviar("PUT", "/api/saldo", "{\"monto\":-10000000000}").statusCode());
        assertEquals(400, enviar("PUT", "/api/saldo", "{\"monto\":-10000000001}").statusCode());
        assertEquals(400, enviar("PUT", "/api/saldo", "{\"monto\":1.255}").statusCode());
        assertTrue(enviar("PUT", "/api/saldo", "{\"monto\":5}").body().contains("configurado"));
    }

    @Test
    void healthConsultaLaBaseDeDatos() throws Exception {
        var r = get("/health", null);
        assertEquals("{\"status\":\"ok\"}", r.body());
        verify(repo, atLeastOnce()).ping();
    }

    @Test
    void agregarRespetaLimitesDeDescripcionYNoDejaGastoComoIngresos() throws Exception {
        when(repo.agregarManual(eq(1), eq("gasto"), any(), anyString(), eq("Supermercado"), any())).thenReturn(java.util.Optional.of(50L));
        String d80 = "a".repeat(80), d81 = "a".repeat(81);
        assertEquals(201, enviar("POST", "/api/transacciones", "{\"tipo\":\"gasto\",\"monto\":1,\"comercio\":\"" + d80 + "\",\"categoria\":\"Supermercado\"}").statusCode());
        assertEquals(400, enviar("POST", "/api/transacciones", "{\"tipo\":\"gasto\",\"monto\":1,\"comercio\":\"" + d81 + "\",\"categoria\":\"Supermercado\"}").statusCode());
        assertEquals(201, enviar("POST", "/api/transacciones", "{\"tipo\":\"gasto\",\"monto\":10000000000,\"comercio\":\"x\",\"categoria\":\"Supermercado\"}").statusCode());
        assertEquals(400, enviar("POST", "/api/transacciones", "{\"tipo\":\"gasto\",\"monto\":10000000001,\"comercio\":\"x\",\"categoria\":\"Supermercado\"}").statusCode());
        when(repo.categorias(anyInt())).thenReturn(List.of(new Categoria("Supermercado", null, true), new Categoria("Ingresos", null, false)));
        assertEquals(400, enviar("POST", "/api/transacciones", "{\"tipo\":\"gasto\",\"monto\":1,\"comercio\":\"x\",\"categoria\":\"Ingresos\"}").statusCode());
    }

    @Test
    void posibleDuplicadoSeResuelveSoloConUnaRespuestaClara() throws Exception {
        when(repo.resolverDuplicado(1, 7L, true)).thenReturn(true);
        assertEquals(204, enviar("POST", "/api/transacciones/7/duplicado", "{\"misma\":true}").statusCode());
        assertEquals(404, enviar("POST", "/api/transacciones/8/duplicado", "{\"misma\":true}").statusCode());
        assertEquals(400, enviar("POST", "/api/transacciones/7/duplicado", "{}").statusCode());
        verify(repo, never()).resolverDuplicado(anyInt(), anyLong(), eq(false));
    }

    @Test
    void separarUnAvisoUnido() throws Exception {
        when(repo.separarAviso(1, 7L)).thenReturn(java.util.Optional.of(50L));
        var r = enviar("POST", "/api/transacciones/7/separar", "{}");
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("50"));
        when(repo.separarAviso(1, 8L)).thenReturn(java.util.Optional.empty());
        assertEquals(404, enviar("POST", "/api/transacciones/8/separar", "{}").statusCode());
    }

    @Test
    void cambiarTipoSoloAceptaTiposValidos() throws Exception {
        when(repo.cambiarTipo(1, 7L, "traspaso")).thenReturn(true);
        assertEquals(200, enviar("PATCH", "/api/transacciones/7/tipo", "{\"tipo\":\"traspaso\"}").statusCode());
        assertEquals(409, enviar("PATCH", "/api/transacciones/7/tipo", "{\"tipo\":\"gasto\"}").statusCode());
        for (String malo : new String[]{"{}", "{\"tipo\":\"pago_tarjeta\"}", "{\"tipo\":\"x\"}"})
            assertEquals(400, enviar("PATCH", "/api/transacciones/7/tipo", malo).statusCode(), malo);
    }

    @Test
    void lasAccionesNuevasTambienPidenClave() throws Exception {
        for (String ruta : List.of("/api/transacciones/7/duplicado", "/api/transacciones/7/separar")) {
            var req = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"misma\":true}")).build();
            assertEquals(401, http.send(req, HttpResponse.BodyHandlers.ofString()).statusCode());
        }
    }
}
