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
                select t.id, t.fecha, t.monto, t.moneda, t.comercio, coalesce(t.categoria, 'Otros') as categoria, t.tarjeta,
                       t.tipo, t.origen, t.reembolso_de, t.posible_duplicado_de, t.tipo_original,
                       (select sum(r.monto) from transacciones r where r.usuario_id = :u and r.reembolso_de = t.id and r.tipo = 'reembolso') as reembolsado,
                       (select count(*) from avisos_recibidos a where a.usuario_id = :u and a.transaccion_id = t.id and a.estado = 'unido') as unidos
                from transacciones t
                where t.usuario_id = :u and t.fecha >= :desde and t.fecha < :hasta
                order by t.fecha desc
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
                        rs.getString("origen"),
                        rs.getBigDecimal("reembolsado"),
                        rs.getObject("reembolso_de", Long.class),
                        rs.getObject("posible_duplicado_de", Long.class),
                        rs.getInt("unidos"),
                        rs.getString("tipo_original")))
                .list();
    }

    /**
     * Agrega un movimiento hecho a mano. Devuelve su id, o vacío si la base lo descartó por estar ya registrado
     * (mismo monto y comercio a menos de 10 minutos desde otra vía: trigger evitar_compra_duplicada).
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

    /** Borra un movimiento del usuario. La base recuerda su id para que el correo o la app no lo vuelvan a registrar. */
    public boolean borrar(int usuario, long id) {
        return jdbc.sql("delete from transacciones where id = :id and usuario_id = :u")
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
                where c.nombre not in ('Pago de tarjeta', 'Traspaso propio', 'Devoluciones')   -- las pone el tipo: no se eligen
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

    /** "¿Es la misma compra?": true las une, false deja las dos. false si no hay una duda pendiente (o no es del usuario). */
    public boolean resolverDuplicado(int usuario, long id, boolean misma) {
        return jdbc.sql("select resolver_duplicado(:u, :id, :misma)")
                .param("u", usuario).param("id", id).param("misma", misma)
                .query(Boolean.class).single();
    }

    /** "En realidad eran dos": vuelve a crear el movimiento del último aviso unido. Devuelve su id. */
    public Optional<Long> separarAviso(int usuario, long id) {
        return jdbc.sql("select n from separar_aviso(:u, :id) as n where n is not null")
                .param("u", usuario).param("id", id)
                .query(Long.class).optional();
    }

    /** Marca (o desmarca) un traspaso propio o una devolución. false si no es del usuario o el cambio no tiene sentido. */
    public boolean cambiarTipo(int usuario, long id, String tipo) {
        return jdbc.sql("select cambiar_tipo(:u, :id, :tipo)")
                .param("u", usuario).param("id", id).param("tipo", tipo)
                .query(Boolean.class).single();
    }

    /** Gastos (menos lo devuelto) e ingresos (CLP) del usuario por mes calendario de Chile, desde la fecha indicada. */
    public List<HistorialMes> historial(int usuario, OffsetDateTime desde) {
        return jdbc.sql("""
                select to_char(date_trunc('month', t.fecha at time zone 'America/Santiago'), 'YYYY-MM') as mes,
                       coalesce(sum(greatest(t.monto - coalesce(d.devuelto, 0), 0)) filter (where t.tipo = 'gasto'), 0) as gastos,
                       coalesce(sum(t.monto) filter (where t.tipo = 'ingreso'), 0) as ingresos
                from transacciones t
                left join (select reembolso_de, sum(monto) as devuelto from transacciones
                           where usuario_id = :u and tipo = 'reembolso' and reembolso_de is not null
                           group by reembolso_de) d on d.reembolso_de = t.id
                where t.usuario_id = :u and t.moneda = 'CLP' and t.fecha >= :desde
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

    /**
     * Plata que entró y salió (CLP) desde una fecha: [entró, salió]. Una devolución vuelve a la cuenta, así que entra;
     * un traspaso entre cuentas propias no cambia lo que tienes.
     */
    public BigDecimal[] movimientosDesde(int usuario, OffsetDateTime desde) {
        return jdbc.sql("""
                select coalesce(sum(monto) filter (where tipo in ('ingreso', 'reembolso')), 0) as ingresos,
                       coalesce(sum(monto) filter (where tipo = 'gasto'), 0) as gastos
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

    /** ¿Es una clave que existió y se anuló? (teléfono viejo o acceso quitado: no es alguien adivinando claves) */
    public boolean claveAnulada(String hash) {
        return jdbc.sql("select exists (select 1 from claves_usuario where hash = :h and revocada)")
                .param("h", hash)
                .query(Boolean.class)
                .single();
    }

    /** Entra con Google: anula las claves anteriores y guarda los hash nuevos. Devuelve {id, nombre}; vacío = no autorizado. */
    public Optional<Object[]> entrarConGoogle(String correo, String sub, String hashApi, String hashNotificaciones, String hashChat) {
        return jdbc.sql("select usuario_id, nombre from entrar_con_google(:c, :s, :a, :n, :h)")
                .param("c", correo).param("s", sub).param("a", hashApi).param("n", hashNotificaciones).param("h", hashChat)
                .query((rs, i) -> new Object[]{rs.getInt(1), rs.getString(2)})
                .optional();
    }

    /** Une una cuenta de Google a alguien que ya usa la app; false si ya tenía una. */
    public boolean vincularGoogle(int usuario, String correo, String sub) {
        return jdbc.sql("select vincular_google(:u, :c, :s)").param("u", usuario).param("c", correo).param("s", sub)
                .query(Boolean.class).single();
    }

    public List<cl.gastos.model.Modelos.Persona> personas() {
        return jdbc.sql("select id, nombre, correo, vinculada, con_acceso from listar_personas()")
                .query((rs, i) -> new cl.gastos.model.Modelos.Persona(rs.getInt(1), rs.getString(2), rs.getString(3),
                        rs.getBoolean(4), rs.getBoolean(5)))
                .list();
    }

    public int agregarPersona(String nombre, String correo) {
        return jdbc.sql("select agregar_persona(:n, :c)").param("n", nombre).param("c", correo).query(Integer.class).single();
    }

    /** correo null = quitar el acceso. false si no existe o es el dueño. */
    public boolean cambiarCorreoPersona(int id, String correo) {
        return jdbc.sql("select cambiar_correo_persona(:i, :c)").param("i", id).param("c", correo, java.sql.Types.VARCHAR)
                .query(Boolean.class).single();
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
