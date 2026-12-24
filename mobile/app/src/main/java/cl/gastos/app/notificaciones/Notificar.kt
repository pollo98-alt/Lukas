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

/**
 * Notificaciones informativas de Lukas (resumen del mes, cobros que vienen). Con el teléfono bloqueado
 * solo se ve `publico` (sin montos ni comercios).
 */
object Notificar {
    data class Canal(val id: String, val nombre: String, val descripcion: String)

    val RESUMEN = Canal("resumen_mensual", "Resumen del mes", "El día 1, cuánto gastaste el mes anterior")
    val COBROS = Canal("cobros_fijos", "Cobros que vienen", "Avisa 2 días antes de un cobro que se repite cada mes")

    val AVISOS = Canal("lectura_avisos", "Lectura de avisos", "Avisa si Lukas dejó de poder leer los avisos del banco")

    /** Devuelve false si no se pudo mostrar (falta el permiso de notificaciones de Lukas). */
    fun enviar(ctx: Context, canal: Canal, id: Int, titulo: String, texto: String, publico: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(canal.id) == null) {
            nm.createNotificationChannel(NotificationChannel(canal.id, canal.nombre, NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = canal.descripcion })
        }
        val abrir = PendingIntent.getActivity(ctx, id, Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, canal.id)
            .setSmallIcon(R.drawable.ic_stat_gastos)
            .setColor(0xFF1C5CAB.toInt())
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(ctx, canal.id).setSmallIcon(R.drawable.ic_stat_gastos)
                .setContentTitle(publico).setContentText("Desbloquea para ver el detalle").build())
            .build()
        return runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }.isSuccess
    }
}
