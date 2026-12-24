package cl.gastos.app.notificaciones

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cl.gastos.app.MainActivity
import cl.gastos.app.R
import cl.gastos.app.data.ApiClient
import cl.gastos.app.data.Preferencias
import cl.gastos.app.data.ResumenMes
import java.text.NumberFormat
import java.util.Locale

/**
 * Avisa ANTES de pasarse: al llegar al 80% del presupuesto de una categoría y al superarlo (100%).
 * Se revisa cada vez que se registra un movimiento nuevo. Cada aviso sale una sola vez por mes y categoría.
 */
object AlertasPresupuesto {
    private const val CANAL = "alertas_presupuesto"
    private val clp = NumberFormat.getIntegerInstance(Locale.forLanguageTag("es-CL"))

    /** Umbrales alcanzados: (categoría, porcentaje del presupuesto: 80 o 100, total, presupuesto). */
    fun umbrales(r: ResumenMes): List<Triple<String, Int, Pair<Double, Double>>> =
        r.porCategoria.orEmpty().mapNotNull { c ->
            val p = c.presupuesto?.takeIf { it > 0 } ?: return@mapNotNull null
            val umbral = when {
                c.total >= p -> 100
                c.total >= p * 0.8 -> 80
                else -> return@mapNotNull null
            }
            Triple(c.categoria, umbral, c.total to p)
        }

    suspend fun revisar(ctx: Context) {
        Preferencias.iniciar(ctx)
        if (!Preferencias.alertasPresupuesto.value) return
        val r = runCatching { ApiClient.api.resumen(null) }.getOrNull() ?: return
        for ((cat, umbral, montos) in umbrales(r)) {
            // Clave por mes, categoría y umbral: el aviso del 80% y el del 100% salen una vez cada uno
            val clave = "${r.mes}_${cat}_$umbral"
            if (Preferencias.alertaEnviada(ctx, clave)) continue
            val (total, presupuesto) = montos
            val enviada = avisar(ctx, cat,
                if (umbral >= 100) "Te pasaste del presupuesto en $cat"
                else "Llevas el ${(total / presupuesto * 100).toInt()}% de tu presupuesto en $cat",
                if (umbral >= 100) "Vas en $${clp.format(total.toLong())} de $${clp.format(presupuesto.toLong())} este mes " +
                    "(+$${clp.format((total - presupuesto).toLong())})."
                else "Te quedan $${clp.format((presupuesto - total).toLong())} de $${clp.format(presupuesto.toLong())} este mes.")
            if (enviada) Preferencias.marcarAlertaNueva(ctx, clave)
        }
    }

    private fun avisar(ctx: Context, categoria: String, titulo: String, texto: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CANAL) == null) {
            nm.createNotificationChannel(NotificationChannel(CANAL, "Alertas de presupuesto",
                NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Avisa al llegar al 80% y al 100% del presupuesto" })
        }
        val abrir = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CANAL)
            .setSmallIcon(R.drawable.ic_stat_gastos)
            .setColor(0xFF1C5CAB.toInt())
            .setContentTitle(titulo)
            .setContentText(texto)
            .setContentIntent(abrir)
            .setAutoCancel(true)
            // Con el teléfono bloqueado no se muestran montos
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(ctx, CANAL).setSmallIcon(R.drawable.ic_stat_gastos)
                .setContentTitle("Alerta de presupuesto").setContentText("Desbloquea para ver el detalle").build())
            .build()
        return runCatching { NotificationManagerCompat.from(ctx).notify(("presupuesto_$categoria").hashCode(), n) }.isSuccess
    }
}
