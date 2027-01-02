package cl.gastos.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Ajustes de la app (no son secretos: las claves van cifradas aparte, en Credenciales). */
object Preferencias {
    private var prefs: SharedPreferences? = null

    private val _corregirMontos = MutableStateFlow(false)
    /** Si está activo, al tocar un movimiento se puede corregir su monto (oculto por defecto: la app es automática). */
    val corregirMontos: StateFlow<Boolean> = _corregirMontos

    private val _alertasPresupuesto = MutableStateFlow(true)
    /** Aviso al llegar al 80% y al 100% del presupuesto de una categoría. */
    val alertasPresupuesto: StateFlow<Boolean> = _alertasPresupuesto

    private val _resumenMensual = MutableStateFlow(true)
    /** Notificación el día 1 con el resumen del mes anterior. */
    val resumenMensual: StateFlow<Boolean> = _resumenMensual

    private val _recordatoriosCobros = MutableStateFlow(true)
    /** Aviso 2 días antes de un cobro que se repite cada mes (Netflix, gimnasio, cuentas…). */
    val recordatoriosCobros: StateFlow<Boolean> = _recordatoriosCobros

    private val _montosOcultos = MutableStateFlow(false)
    /** El ojo de Inicio: oculta los montos en toda la app y se recuerda al cerrarla. */
    val montosOcultos: StateFlow<Boolean> = _montosOcultos

    @Synchronized
    fun iniciar(ctx: Context) {
        if (prefs != null) return
        val p = ctx.applicationContext.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
        prefs = p
        _corregirMontos.value = p.getBoolean("corregir_montos", false)
        _alertasPresupuesto.value = p.getBoolean("alertas_presupuesto", true)
        _montosOcultos.value = p.getBoolean("montos_ocultos", false)
        _resumenMensual.value = p.getBoolean("resumen_mensual", true)
        _recordatoriosCobros.value = p.getBoolean("recordatorios_cobros", true)
    }

    fun cambiarMontosOcultos(ctx: Context, ocultos: Boolean) {
        iniciar(ctx); prefs!!.edit().putBoolean("montos_ocultos", ocultos).apply(); _montosOcultos.value = ocultos
    }

    fun cambiarResumenMensual(ctx: Context, activo: Boolean) {
        iniciar(ctx); prefs!!.edit().putBoolean("resumen_mensual", activo).apply(); _resumenMensual.value = activo
    }

    fun cambiarRecordatoriosCobros(ctx: Context, activo: Boolean) {
        iniciar(ctx); prefs!!.edit().putBoolean("recordatorios_cobros", activo).apply(); _recordatoriosCobros.value = activo
    }

    fun cambiarCorregirMontos(ctx: Context, activo: Boolean) {
        iniciar(ctx); prefs!!.edit().putBoolean("corregir_montos", activo).apply(); _corregirMontos.value = activo
    }

    fun cambiarAlertasPresupuesto(ctx: Context, activo: Boolean) {
        iniciar(ctx); prefs!!.edit().putBoolean("alertas_presupuesto", activo).apply(); _alertasPresupuesto.value = activo
    }

    /** Entró otra persona en este teléfono: las alertas que ya vio la anterior no cuentan para ella. */
    @Synchronized
    fun olvidarAlertas(ctx: Context) {
        iniciar(ctx)
        val e = prefs!!.edit()
        prefs!!.all.keys.filter { it.startsWith("alerta_") }.forEach { e.remove(it) }
        e.apply()
    }

    /** ¿Ya salió esta alerta? Sirve para marcarla recién cuando de verdad se envió. */
    @Synchronized
    fun alertaEnviada(ctx: Context, clave: String): Boolean {
        iniciar(ctx)
        return prefs!!.getBoolean("alerta_$clave", false)
    }

    /** Para no repetir la misma alerta: devuelve true solo la primera vez que se marca esa clave. */
    @Synchronized
    fun marcarAlertaNueva(ctx: Context, clave: String): Boolean {
        iniciar(ctx)
        val k = "alerta_$clave"
        if (prefs!!.getBoolean(k, false)) return false
        prefs!!.edit().putBoolean(k, true).apply()
        return true
    }
}
