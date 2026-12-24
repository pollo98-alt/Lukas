package cl.gastos.app.data

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId

/** Un cobro que se repite cada mes (suscripciones, cuentas, arriendo…). */
data class CobroFijo(
    val nombre: String,
    val categoria: String?,
    val monto: Double,          // el último monto cobrado
    val dia: Int,               // día del mes en que suele cobrarse
    val proximo: LocalDate,     // próxima fecha esperada
    val pagadoEsteMes: Boolean,
)

/**
 * Detecta cobros fijos mirando los últimos meses: mismo comercio en al menos 2 de los 3 meses anteriores,
 * una vez al mes (no compras frecuentes como el supermercado o Uber) y con un monto parecido (±25%).
 * Todo se calcula en el teléfono con los movimientos que ya existen: no tiene costo.
 */
object CobrosFijos {
    /** Categorías de compras del día a día: aunque se repitan, no son "cobros fijos". */
    private val DEL_DIA_A_DIA = setOf("Supermercado", "Comida y delivery", "Transporte", "Compras y retail", "Ingresos")

    fun detectar(porMes: Map<YearMonth, List<Transaccion>>, hoy: LocalDate, zona: ZoneId = ZoneId.systemDefault()): List<CobroFijo> {
        val actual = YearMonth.from(hoy)
        val anteriores = (1L..3L).map { actual.minusMonths(it) }.toSet()
        data class Mov(val nombre: String, val categoria: String?, val monto: Double, val fecha: LocalDate)
        val movs = porMes.values.flatten()
            .filter { it.gastoNeto > 0 && it.moneda == "CLP" && it.categoria !in DEL_DIA_A_DIA }
            .mapNotNull { t ->
                runCatching { OffsetDateTime.parse(t.fecha).atZoneSameInstant(zona).toLocalDate() }.getOrNull()
                    ?.let { Mov(t.nombreVisible.trim(), t.categoria, t.monto, it) }
            }
        return movs.groupBy { it.nombre.lowercase() }.values.mapNotNull { lista ->
            val porMesDelComercio = lista.groupBy { YearMonth.from(it.fecha) }
            val mesesAnteriores = porMesDelComercio.keys.count { it in anteriores }
            if (mesesAnteriores < 2) return@mapNotNull null
            // Una vez al mes (si son muchas compras al mes, es consumo frecuente, no un cobro fijo)
            if (lista.size.toDouble() / porMesDelComercio.size > 1.5) return@mapNotNull null
            val montos = porMesDelComercio.values.map { m -> m.maxByOrNull { it.fecha }!!.monto }.sorted()
            val mediana = montos[montos.size / 2]
            if (mediana <= 0 || (montos.last() - montos.first()) / mediana > 0.25) return@mapNotNull null
            val dias = lista.map { it.fecha.dayOfMonth }.sorted()
            val dia = dias[dias.size / 2]
            // Un cobro fijo cae más o menos el mismo día cada mes (una farmacia o un bar, no)
            if (dias.any { kotlin.math.abs(it - dia) > 5 }) return@mapNotNull null
            val pagado = actual in porMesDelComercio
            val mesProximo = if (pagado) actual.plusMonths(1) else actual
            val ultimo = lista.maxByOrNull { it.fecha }!!
            CobroFijo(ultimo.nombre, ultimo.categoria, ultimo.monto, dia, mesProximo.atDay(dia.coerceAtMost(mesProximo.lengthOfMonth())), pagado)
        }.sortedBy { it.proximo }.take(10)
    }
}
