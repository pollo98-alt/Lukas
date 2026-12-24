package cl.gastos.repo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Todas las consultas del backend contra PostgreSQL de verdad y con el rol limitado gastos_api (no "postgres").
 * Se ejecuta solo si existe LUKAS_PG_PRUEBA (host:puerto/base) y ÚNICAMENTE contra este computador:
 *   bash database/pruebas/preparar.sh
 *   LUKAS_PG_PRUEBA=127.0.0.1:55432/lukas_prueba ./mvnw test -Dtest=RepositorioPostgresTest
 */
@EnabledIfEnvironmentVariable(named = "LUKAS_PG_PRUEBA", matches = "127\\.0\\.0\\.1:\\d+/lukas_prueba\\w*")
class RepositorioPostgresTest {

    private static final String CLAVE_LOCAL = "solo-pruebas-locales";
    static final int ANA = 2, BETO = 3;

    final JdbcClient admin = JdbcClient.create(conexion("postgres"));
    final GastosRepository repo = new GastosRepository(JdbcClient.create(conexion("gastos_api")));
    final OffsetDateTime ahora = OffsetDateTime.now().withNano(0);

    static DriverManagerDataSource conexion(String rol) {
        return new DriverManagerDataSource("jdbc:postgresql://" + System.getenv("LUKAS_PG_PRUEBA"), rol, CLAVE_LOCAL);
    }

    @BeforeEach
    void limpiar() {
        for (String t : new String[]{"transacciones", "movimientos_borrados", "presupuestos", "saldo_base", "claves_usuario"})
            admin.sql("delete from " + t).update();
    }

    long gasto(int usuario, long monto, String comercio) {
        return repo.agregarManual(usuario, "gasto", BigDecimal.valueOf(monto), comercio, "Otros", ahora).orElseThrow();
    }

    @Test
    void elRolLimitadoPuedeHacerTodoLoQueHaceElBackend() {
        repo.ping();
        assertTrue(repo.versionApp().isEmpty());
        long id = gasto(ANA, 5_000, "ALMACEN UNO");
        assertEquals(1, repo.listar(ANA, ahora.minusDays(1), ahora.plusDays(1)).size());
        assertTrue(repo.actualizarCategoria(ANA, id, "Supermercado"));
        assertNull(repo.aprenderCategoria(ANA, id).aprendida());
        assertTrue(repo.corregirMonto(ANA, id, BigDecimal.valueOf(6_000)));
        assertEquals(1, repo.historial(ANA, ahora.minusDays(1)).size());
        assertTrue(repo.actualizarPresupuesto(ANA, "Otros", BigDecimal.TEN));
        assertTrue(repo.actualizarPresupuesto(ANA, "Otros", BigDecimal.ONE));
        assertEquals(0, BigDecimal.ONE.compareTo(repo.categorias(ANA).stream()
                .filter(c -> c.nombre().equals("Otros")).findFirst().orElseThrow().presupuestoMensual()));
        assertTrue(repo.actualizarPresupuesto(ANA, "Otros", null));
        repo.fijarSaldo(ANA, BigDecimal.valueOf(1));
        repo.fijarSaldo(ANA, BigDecimal.valueOf(100_000));
        assertEquals(0, BigDecimal.valueOf(100_000).compareTo((BigDecimal) repo.saldoBase(ANA).orElseThrow()[0]));
        assertEquals(0, BigDecimal.valueOf(6_000).compareTo(repo.movimientosDesde(ANA, ahora.minusMinutes(1))[1]));
        assertTrue(repo.usuarioPorHashApi("no-existe").isEmpty());
        assertTrue(repo.borrar(ANA, id));
    }

    @Test
    void unUsuarioNoVeNiCambiaLoDeOtro() {
        long id = gasto(ANA, 5_000, "ALMACEN UNO");
        assertTrue(repo.listar(BETO, ahora.minusDays(1), ahora.plusDays(1)).isEmpty());
        assertFalse(repo.actualizarCategoria(BETO, id, "Salud"));
        assertFalse(repo.corregirMonto(BETO, id, BigDecimal.ONE));
        assertFalse(repo.borrar(BETO, id));
        assertEquals(1, repo.listar(ANA, ahora.minusDays(1), ahora.plusDays(1)).size());
    }

    @Test
    void elRolLimitadoNoPuedeSalirseDeLoSuyo() {
        var api = JdbcClient.create(conexion("gastos_api"));
        for (String sql : new String[]{"truncate transacciones", "drop table transacciones", "select * from usuarios",
                "select descripcion_original from transacciones", "update categorias set presupuesto_mensual = 1",
                "select * from crear_claves_usuario('intruso')", "create table intrusa (id int)"})
            assertThrows(org.springframework.dao.DataAccessException.class, () -> {
                if (sql.startsWith("select")) api.sql(sql).query().listOfRows(); else api.sql(sql).update();
            }, sql);
    }
}
