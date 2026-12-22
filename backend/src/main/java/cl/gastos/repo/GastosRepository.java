package cl.gastos.repo;

import cl.gastos.model.Modelos.Categoria;
import cl.gastos.model.Modelos.HistorialMes;
import cl.gastos.model.Modelos.Transaccion;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Acceso a datos. MULTIUSUARIO: todo método recibe el usuario (sale de su API key, ver ApiKeyFilter) y TODA consulta
 * filtra por él. Así nadie puede leer ni cambiar datos de otro, ni siquiera adivinando ids (OWASP API1: BOLA).
 */
@Repository
public class GastosRepository {

    private final JdbcClient jdbc;

    public GastosRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Transacciones del usuario en [desde, hasta), más recientes primero. */
    public List<Transaccion> listar(int usuario, OffsetDateTime desde, OffsetDateTime hasta) {
        return jdbc.sql("""
                select id, fecha, monto, moneda, comercio, coalesce(categoria, 'Otros') as categoria, tarjeta, tipo, origen
                from transacciones
                where usuario_id = :u and fecha >= :desde and fecha < :hasta
                order by fecha desc
                """)
                .param("u", usuario)
                .param("desde", desde)
                .param("hasta", hasta)
                .query((rs, i) -> new Transaccion(
                        rs.getLong("id"),
                        rs.getObject("fecha", OffsetDateTime.class),
                        rs.getBigDecimal("monto"),
                        rs.getString("moneda"),
                        rs.getString("comercio"),
                        rs.getString("categoria"),
                        rs.getString("tarjeta"),
                        rs.getString("tipo"),
                        rs.getString("origen")))
                .list();
    }

    /**
     * Agrega un movimiento hecho a mano. Devuelve su id, o vacío si la base lo descartó por estar ya registrado
     * (mismo monto a menos de 10 minutos desde otra vía: trigger evitar_compra_duplicada).
     */
    public java.util.Optional<Long> agregarManual(int usuario, String tipo, BigDecimal monto, String comercio,
                                                  String categoria, OffsetDateTime fecha) {
        return jdbc.sql("""
                insert into transacciones (usuario_id, origen_id, origen, tipo, app_origen, fecha, monto, moneda,
                                           comercio, categoria, categoria_manual, banco, descripcion_original)
                values (:u, :origenId, 'manual', :tipo, 'manual', :fecha, :monto, 'CLP',
                        :comercio, :categoria, true, 'Manual', 'Agregado a mano en la app')
                returning id
                """)
                .param("u", usuario)
                .param("origenId", "manual:" + java.util.UUID.randomUUID())
                .param("tipo", tipo)
                .param("fecha", fecha)
                .param("monto", monto)
                .param("comercio", comercio)
                .param("categoria", categoria)
                .query(Long.class)
                .optional();
    }

    /** Borra un movimiento agregado a mano (los que vienen del banco no se pueden borrar desde la app). */
    public boolean borrarManual(int usuario, long id) {
        return jdbc.sql("delete from transacciones where id = :id and usuario_id = :u and origen = 'manual'")
                .param("id", id)
                .param("u", usuario)
                .update() == 1;
    }

    /** Categorías (comunes) con el presupuesto de ESTE usuario. */
    public List<Categoria> categorias(int usuario) {
        return jdbc.sql("""
                select c.nombre, p.monto as presupuesto, c.es_esencial
                from categorias c
                left join presupuestos p on p.categoria = c.nombre and p.usuario_id = :u
                where c.nombre <> 'Pago de tarjeta'   -- solo la usan los pagos de la tarjeta (no se elige)
                order by c.nombre
                """)
                .param("u", usuario)
                .query((rs, i) -> new Categoria(
                        rs.getString("nombre"),
                        rs.getBigDecimal("presupuesto"),
                        rs.getBoolean("es_esencial")))
                .list();
    }

    /** Solo cambia la transacción si es del usuario (si no, responde como "no encontrada"). */
    public boolean actualizarCategoria(int usuario, long id, String categoria) {
        return jdbc.sql("update transacciones set categoria = :cat, categoria_manual = true where id = :id and usuario_id = :u")
                .param("cat", categoria)
                .param("id", id)
                .param("u", usuario)
                .update() == 1;
    }

    /**
     * Después de un cambio manual: si los 2 últimos cambios del usuario para ese comercio coinciden, la base de datos
     * "aprende" (las compras nuevas llegan con esa categoría) y corrige las anteriores que no tocó (migración 016).
     */
    public cl.gastos.model.Modelos.Aprendizaje aprenderCategoria(int usuario, long id) {
        return jdbc.sql("select aprendida, corregidas from aprender_categoria(:u, :id)")
                .param("u", usuario)
                .param("id", id)
                .query((rs, i) -> new cl.gastos.model.Modelos.Aprendizaje(rs.getString("aprendida"), rs.getInt("corregidas")))
                .optional().orElse(new cl.gastos.model.Modelos.Aprendizaje(null, 0));
    }

    /** Corrige el monto (queda guardado el original del banco la primera vez que se corrige). */
    public boolean corregirMonto(int usuario, long id, BigDecimal monto) {
        return jdbc.sql("""
                update transacciones set monto_original = coalesce(monto_original, monto), monto = :monto
                where id = :id and usuario_id = :u
                """)
                .param("monto", monto)
                .param("id", id)
                .param("u", usuario)
                .update() == 1;
    }

    /** Gastos e ingresos (CLP) del usuario por mes calendario de Chile, desde la fecha indicada. */
    public List<HistorialMes> historial(int usuario, OffsetDateTime desde) {
        return jdbc.sql("""
                select to_char(date_trunc('month', fecha at time zone 'America/Santiago'), 'YYYY-MM') as mes,
                       coalesce(sum(monto) filter (where tipo = 'gasto'), 0)   as gastos,
                       coalesce(sum(monto) filter (where tipo = 'ingreso'), 0) as ingresos
                from transacciones
                where usuario_id = :u and moneda = 'CLP' and fecha >= :desde
                group by 1
                order by 1
                """)
                .param("u", usuario)
                .param("desde", desde)
                .query((rs, i) -> new HistorialMes(rs.getString("mes"), rs.getBigDecimal("gastos"),
                        rs.getBigDecimal("ingresos")))
                .list();
    }

    /** Presupuesto del usuario para una categoría (null = quitarlo). false si la categoría no existe. */
    public boolean actualizarPresupuesto(int usuario, String categoria, BigDecimal monto) {
        boolean existe = jdbc.sql("select exists (select 1 from categorias where nombre = :cat)")
                .param("cat", categoria).query(Boolean.class).single();
        if (!existe) return false;
        if (monto == null || monto.signum() == 0) {
            jdbc.sql("delete from presupuestos where usuario_id = :u and categoria = :cat")
                    .param("u", usuario).param("cat", categoria).update();
        } else {
            jdbc.sql("""
                    insert into presupuestos (usuario_id, categoria, monto) values (:u, :cat, :monto)
                    on conflict (usuario_id, categoria) do update set monto = excluded.monto
                    """)
                    .param("u", usuario).param("cat", categoria).param("monto", monto).update();
        }
        return true;
    }

    /** Saldo base del usuario: { monto, desde } o vacío si nunca lo configuró. */
    public Optional<Object[]> saldoBase(int usuario) {
        return jdbc.sql("select monto, desde from saldo_base where usuario_id = :u")
                .param("u", usuario)
                .query((rs, i) -> new Object[]{rs.getBigDecimal("monto"), rs.getObject("desde", OffsetDateTime.class)})
                .optional();
    }

    public void fijarSaldo(int usuario, BigDecimal monto) {
        jdbc.sql("""
                insert into saldo_base (usuario_id, monto, desde) values (:u, :monto, now())
                on conflict (usuario_id) do update set monto = excluded.monto, desde = excluded.desde
                """)
                .param("u", usuario)
                .param("monto", monto)
                .update();
    }

    /** Ingresos y gastos en CLP del usuario registrados desde una fecha: [ingresos, gastos]. */
    public BigDecimal[] movimientosDesde(int usuario, OffsetDateTime desde) {
        return jdbc.sql("""
                select coalesce(sum(monto) filter (where tipo = 'ingreso'), 0) as ingresos,
                       coalesce(sum(monto) filter (where tipo = 'gasto'), 0)   as gastos
                from transacciones
                where usuario_id = :u and moneda = 'CLP' and fecha >= :desde
                """)
                .param("u", usuario)
                .param("desde", desde)
                .query((rs, i) -> new BigDecimal[]{rs.getBigDecimal("ingresos"), rs.getBigDecimal("gastos")})
                .single();
    }

    /** Usuario dueño de una API key (por su hash SHA-256), si existe y no está revocada. */
    public Optional<Integer> usuarioPorHashApi(String hash) {
        return jdbc.sql("select usuario_id from claves_usuario where hash = :h and tipo = 'api' and not revocada")
                .param("h", hash)
                .query(Integer.class)
                .optional();
    }

    /** Última versión publicada de la app; vacío si todavía no se publica ninguna. Es igual para todos los usuarios. */
    public Optional<cl.gastos.model.Modelos.VersionApp> versionApp() {
        return jdbc.sql("select version_code, version_name, url, sha256, notas from version_app where id = 1")
                .query((rs, i) -> new cl.gastos.model.Modelos.VersionApp(rs.getInt("version_code"), rs.getString("version_name"),
                        rs.getString("url"), rs.getString("sha256"), rs.getString("notas")))
                .optional();
    }

    public void ping() {
        jdbc.sql("select 1").query(Integer.class).single();
    }
}
