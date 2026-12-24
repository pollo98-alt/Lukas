package cl.gastos.app.notificaciones

import android.content.Context
import androidx.work.*
import cl.gastos.app.BuildConfig
import cl.gastos.app.data.ApiClient
import cl.gastos.app.data.CobrosFijos
import cl.gastos.app.data.Credenciales
import cl.gastos.app.data.Preferencias
import cl.gastos.app.widget.WidgetSaldo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Tareas que corren solas cada ~6 horas (con internet), aunque la app esté cerrada:
 *  - actualiza el widget de saldo,
 *  - revisa las alertas de presupuesto,
 *  - el día 1 (hasta el 3, por si el teléfono estuvo apagado) avisa el resumen del mes anterior,
 *  - avisa 2 días antes de un cobro que se repite cada mes,
 *  - vuelve a conectar la lectura de avisos del banco si Android la apagó (o avisa si falta el permiso).
 * Cada aviso sale una sola vez (Preferencias.marcarAlertaNueva). Usa la misma API que la app: sin costo extra.
 */
class TareasDiarias(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    companion object {
        private const val NOMBRE = "tareas-diarias"
        private val esCL: Locale = Locale.forLanguageTag("es-CL")
        private fun clp(v: Double) = "$" + NumberFormat.getIntegerInstance(esCL).format(Math.round(v))

        fun programar(ctx: Context) {
            if (BuildConfig.DEMO) return
            val req = PeriodicWorkRequestBuilder<TareasDiarias>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(NOMBRE, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        Credenciales.iniciar(ctx)
        Preferencias.iniciar(ctx)
        if (Credenciales.actuales() == null) return@withContext Result.success()   // sin claves no hay nada que consultar
        val api = ApiClient.api
        val hoy = LocalDate.now()

        // 0) Lectura de los avisos del banco: sin ella no se registra nada y no se nota
        runCatching {
            if (NotificacionListener.asegurarConexion(ctx)) EnvioWorker.programar(ctx)
            else if (!BuildConfig.DEMO) {
                val clave = "permiso_${hoy.year}_${hoy.dayOfYear / 7}"   // como mucho una vez por semana
                if (!Preferencias.alertaEnviada(ctx, clave) && Notificar.enviar(ctx, Notificar.AVISOS, "permiso".hashCode(),
                        "⚠️ Lukas no está leyendo los avisos del banco", "Tus compras no se están registrando. Abre Lukas y activa el acceso a notificaciones.",
                        "Lukas necesita tu atención")) Preferencias.marcarAlertaNueva(ctx, clave)
            }
        }

        // 1) Widget
        runCatching {
            val r = api.resumen(null)
            WidgetSaldo.iniciar(ctx)
            WidgetSaldo.guardar(runCatching { api.saldo().saldo }.getOrNull(), r.total, YearMonth.parse(r.mes))
        }

        // 2) Alertas de presupuesto (por si algo se registró por otra vía, como el correo)
        runCatching { AlertasPresupuesto.revisar(ctx) }

        // 3) Resumen del mes anterior (días 1 a 3)
        if (Preferencias.resumenMensual.value && hoy.dayOfMonth <= 3) runCatching {
            val anterior = YearMonth.from(hoy).minusMonths(1)
            // Se marca como enviado recién al final: si el servidor falla, se reintenta en 6 horas (antes se perdía)
            if (!Preferencias.alertaEnviada(ctx, "resumen_$anterior")) {
                val r = api.resumen(anterior.toString())
                val nombreMes = anterior.month.getDisplayName(TextStyle.FULL, esCL)
                val comparacion = r.variacionPct?.let {
                    if (it <= 0) ", ${"%.0f".format(esCL, -it)}% menos que el mes anterior"
                    else ", ${"%.0f".format(esCL, it)}% más que el mes anterior"
                } ?: ""
                val top = r.porCategoria.orEmpty().maxByOrNull { it.total }
                val texto = "Gastaste ${clp(r.total)}$comparacion." +
                    (r.totalIngresos?.takeIf { it > 0 }?.let { " Recibiste ${clp(it)}." } ?: "") +
                    (top?.let { " Donde más gastaste: ${it.categoria} (${clp(it.total)})." } ?: "")
                if (Notificar.enviar(ctx, Notificar.RESUMEN, "resumen_$anterior".hashCode(),
                    "📊 Tu resumen de $nombreMes", texto, "Tu resumen del mes está listo"))
                    Preferencias.marcarAlertaNueva(ctx, "resumen_$anterior")
            }
        }

        // 4) Cobros fijos que vienen en los próximos 2 días
        if (Preferencias.recordatoriosCobros.value) runCatching {
            val actual = YearMonth.from(hoy)
            val porMes = (0L..3L).map { actual.minusMonths(it) }.associateWith { api.transacciones(it.toString()) }
            CobrosFijos.detectar(porMes, hoy)
                .filter { !it.pagadoEsteMes && ChronoUnit.DAYS.between(hoy, it.proximo) in 0..2 }
                .forEach { c ->
                    if (!Preferencias.marcarAlertaNueva(ctx, "cobro_${c.nombre}_${YearMonth.from(c.proximo)}")) return@forEach
                    val cuando = when (ChronoUnit.DAYS.between(hoy, c.proximo)) { 0L -> "Hoy"; 1L -> "Mañana"; else -> "En 2 días" }
                    Notificar.enviar(ctx, Notificar.COBROS, "cobro_${c.nombre}".hashCode(),
                        "🔔 $cuando se cobra ${c.nombre}", "Suele ser ${clp(c.monto)}, cerca del día ${c.dia} de cada mes.",
                        "Se viene un cobro")
                }
        }
        Result.success()
    }
}
