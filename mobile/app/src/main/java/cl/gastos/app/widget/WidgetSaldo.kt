package cl.gastos.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import cl.gastos.app.MainActivity
import cl.gastos.app.R
import java.text.NumberFormat
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Widget de la pantalla de inicio: saldo disponible y lo gastado en el mes. Muestra lo último que la app supo
 * (se actualiza al abrir la app, al registrarse un movimiento y varias veces al día con TareasDiarias).
 * Es opcional: solo aparece si lo agregas desde la pantalla de inicio del teléfono.
 */
class WidgetSaldo : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, vista(ctx)) }
    }

    companion object {
        private val esCL: Locale = Locale.forLanguageTag("es-CL")
        private var app: Context? = null

        fun iniciar(ctx: Context) { app = ctx.applicationContext }

        /** Guarda los datos más recientes y redibuja los widgets que estén en la pantalla. */
        fun guardar(saldo: Double?, gastado: Double?, mes: YearMonth) {
            val ctx = app ?: return
            ctx.getSharedPreferences("widget", Context.MODE_PRIVATE).edit()
                .putString("saldo", saldo?.toString())
                .putString("gastado", gastado?.toString())
                .putString("mes", mes.toString())
                .putString("hora", LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")))
                .apply()
            redibujar(ctx)
        }

        /** Se cerró la sesión o entró otra persona: que el saldo anterior no quede a la vista. */
        fun vaciar() {
            val ctx = app ?: return
            ctx.getSharedPreferences("widget", Context.MODE_PRIVATE).edit().clear().apply()
            redibujar(ctx)
        }

        private fun redibujar(ctx: Context) {
            val manager = AppWidgetManager.getInstance(ctx)
            val ids = manager.getAppWidgetIds(ComponentName(ctx, WidgetSaldo::class.java))
            if (ids.isNotEmpty()) ids.forEach { manager.updateAppWidget(it, vista(ctx)) }
        }

        private fun clp(v: Double): String =
            (if (v < 0) "-$" else "$") + NumberFormat.getIntegerInstance(esCL).format(Math.round(kotlin.math.abs(v)))

        private fun vista(ctx: Context): RemoteViews {
            val p = ctx.getSharedPreferences("widget", Context.MODE_PRIVATE)
            val saldo = p.getString("saldo", null)?.toDoubleOrNull()
            val gastado = p.getString("gastado", null)?.toDoubleOrNull()
            val mes = p.getString("mes", null)?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
            val v = RemoteViews(ctx.packageName, R.layout.widget_saldo)
            v.setTextViewText(R.id.widget_saldo, saldo?.let { clp(it) } ?: "Abre Lukas")
            v.setTextViewText(R.id.widget_gastado,
                if (gastado != null && mes != null) "Gastado en ${mes.month.getDisplayName(TextStyle.FULL, esCL)}: ${clp(gastado)}"
                else "Toca para cargar tus datos")
            v.setTextViewText(R.id.widget_hora, p.getString("hora", null)?.let { "Actualizado $it" } ?: "")
            val abrir = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.widget_raiz, abrir)
            return v
        }
    }
}
