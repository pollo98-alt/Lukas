package cl.gastos.app.data

import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.roundToLong

/**
 * Datos INVENTADOS para la versión "demo" de la app (build type `demo`, se instala aparte como cl.gastos.app.demo).
 * Sirve para capturas y videos promocionales sin mostrar datos reales de nadie. No usa internet ni claves.
 * Todo (totales, categorías, saldo, consejos) se calcula a partir de la lista de movimientos, así siempre cuadra
 * con el mes y el día en que se abra la app.
 */
object ApiDemo : GastosApi {

    private data class Mov(val dia: Int, val hora: String, val comercio: String, val nombre: String,
                           val categoria: String, val monto: Double, val ingreso: Boolean = false, val tarjeta: String? = "4821")

    private val MOVIMIENTOS = listOf(
        Mov(1, "09:05", "REMUNERACION MENSUAL", "Sueldo", "Ingresos", 1_150_000.0, ingreso = true, tarjeta = null),
        Mov(1, "19:40", "LIDER EXPRESS PROVIDENCIA", "Lider", "Supermercado", 38_640.0),
        Mov(2, "08:12", "PAYU UBER TRIP", "Uber", "Transporte", 4_890.0),
        Mov(2, "13:30", "STARBUCKS COSTANERA", "Starbucks", "Comida y delivery", 4_350.0),
        Mov(3, "10:00", "NETFLIX.COM", "Netflix", "Suscripciones", 9_990.0),
        Mov(3, "21:15", "RAPPI CHILE", "Rappi", "Comida y delivery", 14_980.0),
        Mov(4, "08:40", "METRO RED BIP", "Bip! (carga)", "Transporte", 10_000.0),
        Mov(5, "11:20", "ENEL DISTRIBUCION", "Enel (luz)", "Servicios básicos", 32_480.0),
        Mov(6, "13:05", "SPOTIFY P2D9A", "Spotify", "Suscripciones", 5_490.0),
        Mov(6, "18:50", "JUMBO LA REINA", "Jumbo", "Supermercado", 52_310.0),
        Mov(7, "08:30", "COPEC APP", "Copec", "Transporte", 3_200.0),
        Mov(8, "20:10", "CINEPLANET COSTANERA", "Cineplanet", "Entretenimiento", 15_800.0),
        Mov(9, "13:45", "SUBWAY PROVIDENCIA", "Subway", "Comida y delivery", 6_490.0),
        Mov(10, "09:15", "AGUAS ANDINAS", "Aguas Andinas", "Servicios básicos", 14_230.0),
        Mov(10, "17:30", "FARMACIAS CRUZ VERDE", "Cruz Verde", "Salud", 12_990.0),
        Mov(11, "08:20", "PAYU UBER TRIP", "Uber", "Transporte", 6_120.0),
        Mov(12, "12:40", "FALABELLA.COM", "Falabella.com", "Compras y retail", 54_990.0),
        Mov(12, "16:10", "STARBUCKS COSTANERA", "Starbucks", "Comida y delivery", 3_900.0),
        Mov(13, "21:30", "PEDIDOSYA", "PedidosYa", "Comida y delivery", 17_450.0),
        Mov(14, "15:00", "TRANSFERENCIA DE CAMILA", "Camila", "Ingresos", 25_000.0, ingreso = true, tarjeta = null),
        Mov(14, "19:20", "UNIMARC ÑUÑOA", "Unimarc", "Supermercado", 27_880.0),
        Mov(15, "10:00", "ICLOUD APPLE.COM", "iCloud", "Suscripciones", 2_990.0),
        Mov(15, "20:45", "BAR LA VIRGEN", "Bar La Virgen", "Entretenimiento", 18_700.0),
        Mov(16, "09:10", "METRO RED BIP", "Bip! (carga)", "Transporte", 10_000.0),
        Mov(17, "13:20", "JUAN MAESTRO", "Juan Maestro", "Comida y delivery", 8_990.0),
        Mov(18, "08:45", "MOVISTAR HOGAR", "Movistar (internet)", "Servicios básicos", 24_990.0),
        Mov(18, "18:30", "TRANSFERENCIA A DIEGO", "Diego", "Transferencias", 20_000.0, tarjeta = null),
        Mov(19, "12:00", "SMARTFIT", "Smart Fit", "Suscripciones", 14_500.0),
        Mov(20, "19:00", "LIDER EXPRESS PROVIDENCIA", "Lider", "Supermercado", 31_560.0),
        Mov(21, "08:15", "PAYU UBER TRIP", "Uber", "Transporte", 7_340.0),
        Mov(21, "13:10", "STARBUCKS COSTANERA", "Starbucks", "Comida y delivery", 4_350.0),
        Mov(22, "21:00", "RAPPI CHILE", "Rappi", "Comida y delivery", 18_870.0),
        Mov(23, "16:40", "H&M COSTANERA", "H&M", "Compras y retail", 29_990.0),
        Mov(23, "11:30", "FARMACIAS AHUMADA", "Ahumada", "Salud", 8_490.0),
        Mov(24, "09:00", "METRO RED BIP", "Bip! (carga)", "Transporte", 10_000.0),
        Mov(24, "13:15", "OXXO PROVIDENCIA", "Oxxo", "Comida y delivery", 2_890.0),
        Mov(25, "13:20", "STARBUCKS COSTANERA", "Starbucks", "Comida y delivery", 4_350.0),
        Mov(25, "19:30", "JUMBO LA REINA", "Jumbo", "Supermercado", 22_150.0),
        Mov(26, "08:10", "PAYU UBER TRIP", "Uber", "Transporte", 5_880.0),
        Mov(27, "21:10", "PEDIDOSYA", "PedidosYa", "Comida y delivery", 15_990.0),
        Mov(28, "18:00", "LIDER EXPRESS PROVIDENCIA", "Lider", "Supermercado", 36_420.0),
        Mov(29, "20:30", "CINEPLANET COSTANERA", "Cineplanet", "Entretenimiento", 12_400.0),
        Mov(30, "09:20", "METRO RED BIP", "Bip! (carga)", "Transporte", 10_000.0),
    )

    private val PRESUPUESTOS = mapOf(
        "Supermercado" to 230_000.0, "Comida y delivery" to 90_000.0, "Transporte" to 75_000.0,
        "Suscripciones" to 40_000.0, "Entretenimiento" to 60_000.0, "Servicios básicos" to 80_000.0,
    )
    private val ESENCIALES = setOf("Supermercado", "Servicios básicos", "Salud", "Transporte", "Educación")
    private val NOMBRES_CATEGORIAS = listOf(
        "Supermercado", "Comida y delivery", "Transporte", "Servicios básicos", "Suscripciones", "Compras y retail",
        "Entretenimiento", "Salud", "Educación", "Viajes", "Transferencias", "Otros",
    )
    /** Gasto del mes anterior por categoría (para la flecha "vs mes anterior"). */
    private val MES_ANTERIOR = mapOf(
        "Supermercado" to 214_300.0, "Comida y delivery" to 118_900.0, "Transporte" to 71_200.0,
        "Servicios básicos" to 69_800.0, "Suscripciones" to 32_970.0, "Compras y retail" to 96_500.0,
        "Entretenimiento" to 51_300.0, "Salud" to 15_400.0, "Transferencias" to 30_000.0,
    )

    private val zona: ZoneId get() = ZoneId.systemDefault()

    /** Movimientos del mes pedido: en el mes actual, solo los días que ya pasaron. */
    private fun movimientos(mes: YearMonth): List<Transaccion> {
        val hoy = LocalDate.now(zona)
        val actual = YearMonth.from(hoy)
        if (mes.isAfter(actual)) return emptyList()
        val ultimoDia = if (mes == actual) hoy.dayOfMonth else mes.lengthOfMonth()
        return MOVIMIENTOS.filter { it.dia <= ultimoDia }.mapIndexed { i, m ->
            // En meses pasados las compras del día a día caen otros días (las cuentas y suscripciones, el mismo día)
            val dia = if (mes == actual || m.categoria in setOf("Suscripciones", "Servicios básicos", "Ingresos")) m.dia
            else ((m.dia + mes.monthValue * 11) % 28) + 1
            val fecha = OffsetDateTime.of(mes.atDay(dia), LocalTime.parse(m.hora), zona.rules.getOffset(mes.atDay(dia).atStartOfDay()))
            Transaccion(
                id = (mes.monthValue * 1000L) + i, fecha = fecha.toString(), monto = m.monto, moneda = "CLP",
                comercio = m.comercio, categoria = m.categoria, tarjeta = m.tarjeta,
                tipo = if (m.ingreso) "ingreso" else "gasto", nombre = m.nombre, origen = "notificacion",
            )
        }.plus(extras.filter { YearMonth.from(OffsetDateTime.parse(it.fecha)) == mes }).filter { it.id !in borrados }.sortedByDescending { it.fecha }
    }

    /** Movimientos agregados a mano en la demo (solo en memoria: se pierden al cerrar la app). */
    private val extras = mutableListOf<Transaccion>()
    private val borrados = mutableSetOf<Long>()

    override suspend fun agregarMovimiento(body: NuevoMovimiento) {
        val fecha = body.fecha ?: OffsetDateTime.now(zona).toString()
        extras += Transaccion(id = 900_000L + extras.size, fecha = fecha, monto = body.monto.toDouble(), moneda = "CLP",
            comercio = body.comercio, categoria = if (body.tipo == "ingreso") "Ingresos" else body.categoria, tarjeta = null,
            tipo = body.tipo, nombre = body.comercio, origen = "manual")
    }

    override suspend fun borrarMovimiento(id: Long) {
        extras.removeAll { it.id == id }
        borrados += id
    }

    private fun mesDe(mes: String?): YearMonth = mes?.let { runCatching { YearMonth.parse(it) }.getOrNull() } ?: YearMonth.now(zona)

    override suspend fun resumen(mes: String?): ResumenMes {
        val ym = mesDe(mes)
        val tx = movimientos(ym)
        val gastos = tx.filter { !it.esIngreso }
        val ingresos = tx.filter { it.esIngreso }
        val total = gastos.sumOf { it.monto }
        val dias = ym.lengthOfMonth()
        val transcurridos = if (ym == YearMonth.now(zona)) LocalDate.now(zona).dayOfMonth else dias
        val proyeccion = (total / transcurridos * dias / 10).roundToLong() * 10.0
        val anterior = MES_ANTERIOR.values.sum()
        val porCategoria = gastos.groupBy { it.categoria ?: "Otros" }.map { (cat, lista) ->
            val t = lista.sumOf { it.monto }
            GastoCategoria(cat, t, lista.size, if (total > 0) t / total * 100 else 0.0, MES_ANTERIOR[cat], PRESUPUESTOS[cat],
                cat in ESENCIALES, PRESUPUESTOS[cat] ?: ((t * 1.1 / 1000).roundToLong() * 1000.0))
        }.sortedByDescending { it.total }
        val top = gastos.groupBy { it.nombreVisible }.map { (n, l) -> GastoComercio(n, l.sumOf { it.monto }, l.size) }
            .sortedByDescending { it.total }.take(5)
        val remitentes = ingresos.groupBy { it.nombreVisible }.map { (n, l) -> GastoComercio(n, l.sumOf { it.monto }, l.size) }
        val totalIngresos = ingresos.sumOf { it.monto }
        return ResumenMes(
            mes = ym.toString(), total = total, totalMesAnterior = anterior,
            variacionPct = if (anterior > 0) (proyeccion - anterior) / anterior * 100 else null,
            proyeccionCierre = proyeccion, cantidadTransacciones = gastos.size, porCategoria = porCategoria,
            topComercios = top, totalIngresos = totalIngresos, ingresosMesAnterior = 1_150_000.0,
            balance = totalIngresos - total, ingresosPorRemitente = remitentes,
            cantidadCompras = gastos.count { !it.esTransferencia }, cantidadTransferencias = gastos.count { it.esTransferencia },
        )
    }

    override suspend fun recomendaciones(mes: String?): List<Recomendacion> {
        val r = resumen(mes)
        val tx = movimientos(mesDe(mes)).filter { !it.esIngreso }
        val recs = mutableListOf<Recomendacion>()
        r.porCategoria.orEmpty().filter { it.presupuesto != null && it.total > it.presupuesto }.forEach { c ->
            recs += Recomendacion("PRESUPUESTO", "alta", "Te pasaste del presupuesto en ${c.categoria}",
                "Llevas ${pesos(c.total)} de ${pesos(c.presupuesto!!)} (+${pesos(c.total - c.presupuesto)}).", c.total - c.presupuesto)
        }
        r.porCategoria.orEmpty().filter { it.presupuesto != null && it.total <= it.presupuesto && it.total >= it.presupuesto * 0.8 }
            .take(1).forEach { c ->
                recs += Recomendacion("PROYECCION", "media", "Cerca del límite en ${c.categoria}",
                    "Ya usaste el ${Math.round(c.total / c.presupuesto!! * 100)}% de tu presupuesto. Te quedan ${pesos(c.presupuesto - c.total)}.", 0.0)
            }
        val chicas = tx.filter { it.monto < 5_000 && !it.esTransferencia }
        if (chicas.size >= 3) {
            val suma = chicas.sumOf { it.monto }
            recs += Recomendacion("HORMIGA", "media", "Gastos hormiga: ${pesos(suma)}",
                "Hiciste ${chicas.size} compras de menos de \$5.000 (cafés, snacks, viajes cortos). Juntas suman ${pesos(suma)}.",
                (suma / 2 / 10).roundToLong() * 10.0)
        }
        val subs = tx.filter { it.categoria == "Suscripciones" }
        if (subs.isNotEmpty()) {
            recs += Recomendacion("SUSCRIPCION", "baja", "Tienes ${subs.size} suscripciones activas",
                "${subs.joinToString(", ") { it.nombreVisible }} suman ${pesos(subs.sumOf { it.monto })} al mes. ¿Las usas todas?",
                subs.minOf { it.monto })
        }
        return recs
    }

    override suspend fun transacciones(mes: String?, pagosTarjeta: Boolean, traspasos: Boolean): List<Transaccion> = movimientos(mesDe(mes))

    override suspend fun categorias(): List<Categoria> =
        NOMBRES_CATEGORIAS.map { Categoria(it, PRESUPUESTOS[it], it in ESENCIALES) }

    override suspend fun historial(mes: String?, meses: Int): List<HistorialMes> {
        val ym = mesDe(mes)
        val pasados = listOf(702_400.0 to 1_150_000.0, 655_900.0 to 1_150_000.0, 731_200.0 to 1_210_000.0,
            688_300.0 to 1_150_000.0, MES_ANTERIOR.values.sum() to 1_175_000.0)
        return (meses - 1 downTo 0).map { k ->
            val m = ym.minusMonths(k.toLong())
            if (k == 0) {
                val tx = movimientos(m)
                HistorialMes(m.toString(), tx.filter { !it.esIngreso }.sumOf { it.monto }, tx.filter { it.esIngreso }.sumOf { it.monto })
            } else {
                val (g, i) = pasados[(pasados.size - k).coerceIn(0, pasados.lastIndex)]
                HistorialMes(m.toString(), g, i)
            }
        }
    }

    private const val SALDO_BASE = 186_500.0

    override suspend fun versionApp(): retrofit2.Response<VersionApp> = retrofit2.Response.success(null)

    override suspend fun saldo(): Saldo {
        val ym = YearMonth.now(zona)
        val desde = OffsetDateTime.of(ym.atDay(1), LocalTime.of(8, 0), zona.rules.getOffset(ym.atDay(1).atStartOfDay()))
        val tx = movimientos(ym).filter { OffsetDateTime.parse(it.fecha) >= desde }
        val ingresos = tx.filter { it.esIngreso }.sumOf { it.monto }
        val gastos = tx.filter { !it.esIngreso }.sumOf { it.monto }
        return Saldo(true, SALDO_BASE, desde.toString(), ingresos, gastos, SALDO_BASE + ingresos - gastos)
    }

    // En la demo los cambios no se guardan (no hay servidor): se aceptan y listo
    override suspend fun cambiarPresupuesto(nombre: String, body: CambioPresupuesto) {}
    override suspend fun cambiarCategoria(id: Long, body: CambioCategoria) = CategoriaCambiada()
    override suspend fun cambiarTipo(id: Long, body: CambioTipo) {}
    override suspend fun resolverDuplicado(id: Long, body: RespuestaDuplicado) {}
    override suspend fun separar(id: Long) {}
    override suspend fun corregirMonto(id: Long, body: CambioMonto) {}
    override suspend fun fijarSaldo(body: CambioSaldo): Saldo = saldo()

    /** Respuestas del asistente en la demo (calculadas con los datos inventados, sin llamar a Gemini). */
    suspend fun responder(pregunta: String): String {
        delay(1800)   // que se vea el "escribiendo…"
        val r = resumen(null)
        val s = saldo()
        val p = pregunta.lowercase()
        return when {
            Regex("saldo|plata|tengo|disponible|queda").containsMatchIn(p) ->
                "Hoy tienes cerca de ${pesos(s.saldo ?: 0.0)} (es el saldo estimado de Inicio). Desde el 1 del mes recibiste " +
                    "${pesos(s.ingresos)} y gastaste ${pesos(s.gastos)}."
            else -> {
                val comida = r.porCategoria.orEmpty().firstOrNull { it.categoria == "Comida y delivery" }
                val subs = r.porCategoria.orEmpty().firstOrNull { it.categoria == "Suscripciones" }
                val uber = r.topComercios.orEmpty().firstOrNull { it.comercio == "Uber" }
                buildString {
                    append("Revisé tus gastos de este mes. Donde más puedes recortar:\n\n")
                    comida?.let { append("• Comida y delivery: llevas ${pesos(it.total)} en ${it.cantidad} pedidos. Cocinar 2 veces más por semana te ahorraría cerca de ${pesos((it.total * 0.3 / 1000).roundToLong() * 1000.0)}.\n") }
                    subs?.let { append("• Suscripciones: pagas ${pesos(it.total)} al mes. Si pausas una que no uses, ahorras al menos \$5.490.\n") }
                    uber?.let { append("• Uber: ${it.cantidad} viajes por ${pesos(it.total)}. Para trayectos cortos, el metro sale más barato.") }
                        ?: append("• Transporte: agrupa tus viajes y usa más el metro.")
                }
            }
        }
    }

    private fun pesos(v: Double): String = (if (v < 0) "-$" else "$") +
        java.text.NumberFormat.getIntegerInstance(java.util.Locale.forLanguageTag("es-CL")).format(Math.round(kotlin.math.abs(v)))
}
