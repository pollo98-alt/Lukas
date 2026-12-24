package cl.gastos.repo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/** Duplicados, traspasos y devoluciones en PostgreSQL real (migración 019). Datos inventados. Ver RepositorioPostgresTest. */
@EnabledIfEnvironmentVariable(named = "LUKAS_PG_PRUEBA", matches = "127\\.0\\.0\\.1:\\d+/lukas_prueba\\w*")
class DuplicadosPostgresTest {

    static final String BANCO = "cl.android", WALLET = "com.google.android.apps.walletnfcrel";
    static final int ANA = 2, BETO = 3;
    static final ObjectMapper JSON = new ObjectMapper();

    final JdbcClient admin = JdbcClient.create(RepositorioPostgresTest.conexion("postgres"));
    final JdbcClient api = JdbcClient.create(RepositorioPostgresTest.conexion("gastos_api"));
    final OffsetDateTime t0 = OffsetDateTime.now().minusHours(5).withNano(0);

    @BeforeEach
    void limpiar() {
        for (String t : new String[]{"transacciones", "avisos_recibidos", "movimientos_borrados"}) admin.sql("delete from " + t).update();
    }

    record Aviso(int usuario, String id, String app, String tipo, long monto, String comercio, OffsetDateTime fecha, boolean anulacion) {
        Aviso(String app, long monto, String comercio, OffsetDateTime fecha) {
            this(ANA, "notif:" + UUID.randomUUID(), app, "gasto", monto, comercio, fecha, false);
        }
        Aviso tipo(String t) { return new Aviso(usuario, id, app, t, monto, comercio, fecha, anulacion); }
        Aviso de(int u) { return new Aviso(u, id, app, tipo, monto, comercio, fecha, anulacion); }
        Aviso anula() { return new Aviso(usuario, id, app, "reembolso", monto, comercio, fecha, true); }
    }

    /** Igual que n8n: con el rol service_role y la función registrar_movimiento. */
    static JsonNode llega(Aviso a) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("usuario_id", a.usuario); f.put("origen_id", a.id); f.put("app_origen", a.app); f.put("tipo", a.tipo);
        f.put("monto", a.monto); f.put("comercio", a.comercio); f.put("fecha", a.fecha.toString()); f.put("anulacion", a.anulacion);
        if ("gasto".equals(a.tipo) && a.comercio.startsWith("Persona")) f.put("categoria", "Transferencias");
        try (Connection c = RepositorioPostgresTest.conexion("postgres").getConnection(); var st = c.createStatement()) {
            st.execute("set role service_role");
            try (var ps = c.prepareStatement("select registrar_movimiento(?::jsonb)")) {
                ps.setString(1, JSON.writeValueAsString(f));
                var rs = ps.executeQuery();
                rs.next();
                return JSON.readTree(rs.getString(1));
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static String estado(JsonNode r) { return r.get("estado").asText(); }
    int cuantos() { return admin.sql("select count(*) from transacciones").query(Integer.class).single(); }
    String avisos(String estado) {
        return admin.sql("select count(*) from avisos_recibidos where estado = :e").param("e", estado).query(String.class).single();
    }

    @Test
    void f1_dosComprasDistintasConElMismoMontoSeConservanYSePregunta() {
        llega(new Aviso(BANCO, 2_000, "KIOSCO NORTE", t0));
        var r = llega(new Aviso(WALLET, 2_000, "Heladeria Sur", t0.plusMinutes(3)));
        assertEquals("posible_duplicado", estado(r));
        assertEquals(2, cuantos());
    }

    @Test
    void f2_laMismaCompraDesdeBancoYWalletQuedaUnaVezYDejaRastro() {
        llega(new Aviso(BANCO, 8_490, "CAFETAL PRUEBA SANTIAGO CHL", t0));
        var r = llega(new Aviso(WALLET, 8_490, "Cafetal Prueba", t0.plusSeconds(4)));
        assertEquals("unido", estado(r));
        assertFalse(r.get("nuevo").asBoolean());
        assertEquals("CAFETAL PRUEBA SANTIAGO CHL", r.get("comercio").asText());
        assertEquals(1, cuantos());
        assertEquals("1", avisos("unido"));
    }

    @Test
    void laMismaTransferenciaSinNombreEnElAvisoYConNombreEnElCorreoCuentaUnaVez() {
        llega(new Aviso(BANCO, 25_000, "Transferencia recibida", t0).tipo("ingreso"));
        assertEquals("unido", estado(llega(new Aviso("gmail", 25_000, "Persona Uno", t0.plusMinutes(1)).tipo("ingreso"))));
        // Otra persona manda lo mismo enseguida: es otro ingreso, con sus dos avisos
        assertEquals("guardado", estado(llega(new Aviso(BANCO, 25_000, "Transferencia recibida", t0.plusMinutes(3)).tipo("ingreso"))));
        assertEquals("unido", estado(llega(new Aviso("gmail", 25_000, "Persona Dos", t0.plusMinutes(4)).tipo("ingreso"))));
        assertEquals(2, cuantos());
        // Dos nombres distintos, o más de 10 minutos: no se une
        llega(new Aviso(BANCO, 7_000, "Ana Rojas", t0).tipo("ingreso"));
        assertEquals("posible_duplicado", estado(llega(new Aviso("gmail", 7_000, "Luis Mena", t0.plusMinutes(1)).tipo("ingreso"))));
        llega(new Aviso(BANCO, 9_000, "Transferencia recibida", t0).tipo("ingreso"));
        assertEquals("guardado", estado(llega(new Aviso("gmail", 9_000, "Persona Uno", t0.plusMinutes(20)).tipo("ingreso"))));
    }

    @Test
    void f3_siElSegundoAvisoLlegaTardeSePreguntaEnVezDeDuplicarCallado() {
        llega(new Aviso(BANCO, 8_490, "CAFETAL PRUEBA", t0));
        assertEquals("posible_duplicado", estado(llega(new Aviso(WALLET, 8_490, "Cafetal Prueba", t0.plusMinutes(25)))));
        assertEquals("guardado", estado(llega(new Aviso(WALLET, 8_490, "Cafetal Prueba", t0.plusMinutes(90)))));
        // Otro comercio y más de 10 minutos: son dos compras, ni siquiera se pregunta
        assertEquals("guardado", estado(llega(new Aviso(WALLET, 8_490, "Zapateria Oriente", t0.minusMinutes(25)))));
    }

    @Test
    void f4_avisosSimultaneosDeLaMismaCompraDejanUnaSola() throws Exception {
        try (var hilos = Executors.newFixedThreadPool(8)) {
            for (int ronda = 0; ronda < 15; ronda++) {
                limpiar();
                var salida = new CountDownLatch(1);
                List<Future<JsonNode>> fs = new ArrayList<>();
                var banco = new Aviso(BANCO, 5_000, "ALMENDRO PRUEBA CHL", t0);
                var wallet = new Aviso(WALLET, 5_000, "Almendro Prueba", t0.plusSeconds(1));
                for (Aviso a : List.of(banco, wallet, banco, wallet, banco, wallet, banco, wallet))
                    fs.add(hilos.submit(() -> { salida.await(); return llega(a); }));
                salida.countDown();
                int nuevos = 0;
                for (var f : fs) if (f.get().get("nuevo").asBoolean()) nuevos++;
                assertEquals(1, nuevos, "ronda " + ronda);
                assertEquals(1, cuantos(), "ronda " + ronda);
            }
        }
    }

    @Test
    void dosComprasIgualesSeguidasCadaUnaConSusDosAvisosQuedanDos() {
        llega(new Aviso(BANCO, 1_000, "PASAJE PRUEBA", t0));
        llega(new Aviso(WALLET, 1_000, "Pasaje Prueba", t0.plusSeconds(3)));
        assertEquals("guardado", estado(llega(new Aviso(BANCO, 1_000, "PASAJE PRUEBA", t0.plusMinutes(4)))));
        assertEquals("unido", estado(llega(new Aviso(WALLET, 1_000, "Pasaje Prueba", t0.plusMinutes(4)))));
        assertEquals(2, cuantos());
    }

    @Test
    void repetirElMismoAvisoRespondeLoMismoYNoCambiaNada() {
        var a = new Aviso(BANCO, 3_000, "TIENDITA", t0);
        var primera = llega(a);
        var segunda = llega(a);
        assertEquals(estado(primera), estado(segunda));
        assertEquals(primera.get("id"), segunda.get("id"));
        assertEquals(1, cuantos());
    }

    @Test
    void cadaPersonaTieneSusPropiosDuplicados() {
        llega(new Aviso(BANCO, 7_000, "MERCADITO", t0));
        assertEquals("guardado", estado(llega(new Aviso(WALLET, 7_000, "Mercadito", t0).de(BETO))));
    }

    @Test
    void loQueBorraElUsuarioNoVuelveYNoDejaDatos() {
        var a = new Aviso(BANCO, 3_000, "TIENDITA", t0);
        long id = llega(a).get("id").asLong();
        assertEquals(1, api.sql("delete from transacciones where id = :i and usuario_id = 2").param("i", id).update());
        assertEquals("borrado", estado(llega(a)));
        assertEquals(0, cuantos());
        assertEquals(0, admin.sql("select count(*) from avisos_recibidos where datos is not null").query(Integer.class).single());
    }

    private boolean resolver(int usuario, long id, boolean misma) {
        return api.sql("select resolver_duplicado(:u, :i, :m)").param("u", usuario).param("i", id).param("m", misma).query(Boolean.class).single();
    }

    @Test
    void resolverLaDudaSiEsLaMismaDejaUnaYSePuedeSeparar() {
        long primero = llega(new Aviso(BANCO, 9_000, "COMERCIO A", t0)).get("id").asLong();
        long dudoso = llega(new Aviso(WALLET, 9_000, "Otra Cosa", t0.plusMinutes(1))).get("id").asLong();
        assertFalse(resolver(BETO, dudoso, true), "otra persona no puede resolverlo");
        assertTrue(resolver(ANA, dudoso, true));
        assertEquals(1, cuantos());
        assertNull(api.sql("select separar_aviso(3, :i)").param("i", primero).query(Long.class).optional().orElse(null));
        Long nuevo = api.sql("select separar_aviso(2, :i)").param("i", primero).query(Long.class).single();
        assertNotNull(nuevo);
        assertEquals(2, cuantos());
        assertEquals("Otra Cosa", admin.sql("select comercio from transacciones where id = :i").param("i", nuevo).query(String.class).single());
    }

    @Test
    void resolverLaDudaSiSonDosConservaAmbas() {
        llega(new Aviso(BANCO, 9_000, "COMERCIO A", t0));
        long dudoso = llega(new Aviso(WALLET, 9_000, "Otra Cosa", t0.plusMinutes(1))).get("id").asLong();
        assertTrue(resolver(ANA, dudoso, false));
        assertEquals(2, cuantos());
        assertFalse(resolver(ANA, dudoso, false), "ya no hay duda pendiente");
    }

    private boolean tipo(int usuario, long id, String t) {
        return api.sql("select cambiar_tipo(:u, :i, :t)").param("u", usuario).param("i", id).param("t", t).query(Boolean.class).single();
    }

    @Test
    void f5_marcarUnTraspasoPropioLoAprendeYSePuedeDeshacer() {
        long id = llega(new Aviso(BANCO, 50_000, "Persona Ficticia", t0).tipo("ingreso")).get("id").asLong();
        assertFalse(tipo(BETO, id, "traspaso"));
        assertFalse(tipo(ANA, id, "gasto"), "lo que entró no puede ser gasto");
        assertTrue(tipo(ANA, id, "traspaso"));
        assertEquals("traspaso", llega(new Aviso(BANCO, 70_000, "Persona Ficticia", t0.plusHours(1)).tipo("ingreso")).get("tipo").asText());
        assertTrue(tipo(ANA, id, "ingreso"));
        assertEquals("Ingresos", admin.sql("select categoria from transacciones where id = :i").param("i", id).query(String.class).single());
        assertEquals("4", admin.sql("select count(*) from cambios_movimiento where transaccion_id = :i").param("i", id).query(String.class).single());
    }

    @Test
    void f7_laDevolucionSeAsociaASuCompraYNoSeDevuelveDosVeces() {
        long compra = llega(new Aviso(BANCO, 20_000, "ZAPATERIA PRUEBA", t0)).get("id").asLong();
        var r = llega(new Aviso(BANCO, 20_000, "Zapateria Prueba", t0.plusHours(2)).tipo("reembolso"));
        assertEquals("ZAPATERIA PRUEBA", r.get("compra_devuelta").asText());
        assertEquals(compra, admin.sql("select reembolso_de from transacciones where tipo = 'reembolso'").query(Long.class).single());
        assertTrue(llega(new Aviso(BANCO, 20_000, "Zapateria Prueba", t0.plusHours(3)).tipo("reembolso")).get("compra_devuelta").isNull());
    }

    @Test
    void f7_anularUnaCompraNoRegistradaNoInventaPlata() {
        assertEquals("sin_compra", estado(llega(new Aviso(BANCO, 20_000, "NUNCA REGISTRADA", t0).anula())));
        assertEquals(0, cuantos());
        llega(new Aviso(BANCO, 20_000, "ZAPATERIA PRUEBA", t0));
        assertEquals("ZAPATERIA PRUEBA", llega(new Aviso(BANCO, 20_000, "ZAPATERIA PRUEBA", t0.plusMinutes(5)).anula()).get("compra_devuelta").asText());
    }

    @Test
    void compatibleConElFlujoAnteriorQueInsertaDirecto() throws Exception {
        String sql = "insert into transacciones (usuario_id, origen_id, app_origen, fecha, monto, comercio) values (2, ?, ?, ?, 4000, ?) on conflict (origen_id) do nothing";
        try (Connection c = RepositorioPostgresTest.conexion("postgres").getConnection()) {
            c.createStatement().execute("set role service_role");
            for (String[] a : new String[][]{{"gmail:1", "gmail", "COMERCIO Z"}, {"gmail:1", "gmail", "COMERCIO Z"}, {"notif:1", BANCO, "Comercio Z"}}) {
                var ps = c.prepareStatement(sql);
                ps.setString(1, a[0]); ps.setString(2, a[1]); ps.setObject(3, t0); ps.setString(4, a[2]);
                ps.executeUpdate();
            }
        }
        assertEquals(1, cuantos());
        assertEquals("1", avisos("unido"));
    }

    @Test
    void corregirElMontoDejaHistorial() {
        long id = llega(new Aviso(BANCO, 3_000, "TIENDITA", t0)).get("id").asLong();
        assertTrue(new GastosRepository(api).corregirMonto(ANA, id, BigDecimal.valueOf(4_000)));
        assertEquals("3000.00>4000.00", admin.sql("select antes||'>'||despues from cambios_movimiento").query(String.class).single());
    }

    @Test
    void eliminarUnaCuentaBorraTodoLoSuyoYNadaDeOtros() {
        admin.sql("insert into usuarios (id, nombre) values (90, 'temporal_prueba') on conflict do nothing").update();
        llega(new Aviso(BANCO, 3_000, "TIENDITA", t0).de(90));
        llega(new Aviso(BANCO, 3_000, "TIENDITA", t0));
        assertThrows(org.springframework.dao.DataAccessException.class,
                () -> admin.sql("select * from eliminar_usuario('temporal_prueba', 'otro')").query().listOfRows());
        assertThrows(org.springframework.dao.DataAccessException.class,
                () -> api.sql("select * from eliminar_usuario('temporal_prueba', 'temporal_prueba')").query().listOfRows());
        admin.sql("select * from eliminar_usuario('temporal_prueba', 'temporal_prueba')").query().listOfRows();
        assertEquals(1, cuantos());
        assertEquals(0, admin.sql("select (select count(*) from avisos_recibidos where usuario_id = 90) + (select count(*) from movimientos_borrados where usuario_id = 90) + (select count(*) from usuarios where id = 90)").query(Integer.class).single());
    }

    @Test
    void elBackendMuestraDudasUnionesYDescuentaDevoluciones() {
        var repo = new GastosRepository(api);
        llega(new Aviso(BANCO, 20_000, "ZAPATERIA PRUEBA", t0));
        llega(new Aviso(WALLET, 20_000, "Zapateria Prueba", t0.plusSeconds(5)));
        llega(new Aviso(BANCO, 5_000, "Zapateria Prueba", t0.plusMinutes(30)).tipo("reembolso"));
        long a = llega(new Aviso(BANCO, 9_000, "COMERCIO A", t0)).get("id").asLong();
        long b = llega(new Aviso(WALLET, 9_000, "Otra Cosa", t0.plusMinutes(1))).get("id").asLong();
        llega(new Aviso(BANCO, 70_000, "Traspaso entre mis cuentas", t0).tipo("traspaso"));
        var l = repo.listar(ANA, t0.minusDays(1), t0.plusDays(1));
        var zapatos = l.stream().filter(t -> t.comercio().equals("ZAPATERIA PRUEBA")).findFirst().orElseThrow();
        assertEquals(1, zapatos.avisosUnidos());
        assertEquals(0, BigDecimal.valueOf(5_000).compareTo(zapatos.reembolsado()));
        assertEquals(a, l.stream().filter(t -> t.id() == b).findFirst().orElseThrow().posibleDuplicadoDe());
        // Gastos: 15.000 + 9.000 + 9.000. La devolución vuelve a la cuenta; el traspaso no cambia nada
        assertEquals(0, BigDecimal.valueOf(33_000).compareTo(repo.historial(ANA, t0.minusDays(1)).stream()
                .map(cl.gastos.model.Modelos.HistorialMes::gastos).reduce(BigDecimal.ZERO, BigDecimal::add)));
        var m = repo.movimientosDesde(ANA, t0.minusDays(1));
        assertEquals(0, BigDecimal.valueOf(5_000 - 38_000).compareTo(m[0].subtract(m[1])));
        assertTrue(repo.resolverDuplicado(ANA, b, true));
        assertTrue(repo.separarAviso(ANA, a).isPresent());
        assertTrue(repo.separarAviso(ANA, a).isEmpty());
        assertTrue(repo.categorias(ANA).stream().noneMatch(c -> List.of("Traspaso propio", "Devoluciones").contains(c.nombre())));
        assertFalse(repo.cambiarTipo(BETO, a, "traspaso"));
        assertTrue(repo.cambiarTipo(ANA, a, "traspaso"));
    }
}
