package cl.gastos.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Una meta de ahorro: "Vacaciones: juntar $300.000 para marzo". fechaLimite en formato AAAA-MM-DD (opcional). */
data class Meta(val id: String, val nombre: String, val objetivo: Long, val ahorrado: Long = 0, val fechaLimite: String? = null) {
    val progreso: Float get() = if (objetivo <= 0) 0f else (ahorrado.toFloat() / objetivo).coerceIn(0f, 1f)
    val falta: Long get() = (objetivo - ahorrado).coerceAtLeast(0)

    /** Cuánto apartar cada mes para llegar a tiempo (null si no tiene fecha o ya se cumplió). */
    fun porMes(hoy: LocalDate = LocalDate.now()): Long? {
        val limite = fechaLimite?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        if (falta == 0L) return null
        val meses = ChronoUnit.MONTHS.between(YearMonth.from(hoy), YearMonth.from(limite)).coerceAtLeast(0) + 1
        return (falta + meses - 1) / meses
    }
}

/**
 * Metas de ahorro guardadas EN EL TELÉFONO (no en el servidor: no tiene costo). Máximo [MAXIMO].
 * El avance se registra con "Aportar" (o "Sacar" si usaste parte de lo ahorrado).
 */
object Metas {
    const val MAXIMO = 5
    private val gson = com.google.gson.Gson()
    private var app: Context? = null
    private val _metas = MutableStateFlow<List<Meta>>(emptyList())
    val metas: StateFlow<List<Meta>> = _metas

    @Synchronized
    fun iniciar(ctx: Context) {
        if (app != null) return
        app = ctx.applicationContext
        val texto = prefs()?.getString("metas", null) ?: return
        _metas.value = runCatching { gson.fromJson(texto, Array<Meta>::class.java).toList() }.getOrDefault(emptyList())
            .filter { it.nombre.isNotBlank() && it.objetivo > 0 }
    }

    fun agregar(nombre: String, objetivo: Long, fechaLimite: LocalDate?) {
        if (_metas.value.size >= MAXIMO) return
        guardar(_metas.value + Meta(java.util.UUID.randomUUID().toString(), nombre.trim().take(40), objetivo, 0, fechaLimite?.toString()))
    }

    /** monto positivo = aportar; negativo = sacar. Lo ahorrado nunca queda bajo 0. */
    fun aportar(id: String, monto: Long) =
        guardar(_metas.value.map { if (it.id == id) it.copy(ahorrado = (it.ahorrado + monto).coerceAtLeast(0)) else it })

    fun borrar(id: String) = guardar(_metas.value.filterNot { it.id == id })

    /** Entró otra persona en este teléfono: las metas eran de la anterior. */
    fun vaciar() = guardar(emptyList())

    private fun guardar(lista: List<Meta>) {
        _metas.value = lista
        prefs()?.edit()?.putString("metas", gson.toJson(lista))?.apply()
    }

    private fun prefs() = app?.getSharedPreferences("metas", Context.MODE_PRIVATE)
}
