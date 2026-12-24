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

/** Notificación propia: confirma que una compra o transferencia quedó guardada. */
object Avisos {
    private const val CANAL = "movimientos_registrados"

    private fun crearCanal(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CANAL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CANAL, "Movimientos registrados", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Avisa cuando una compra o transferencia se guarda en Lukas"
                }
            )
        }
    }

    /** Lo que n8n guardó (viene en la respuesta del webhook). comercio: el nombre completo, tal como lo escribió el banco. */
    data class Movimiento(
        val tipo: String?, val monto: Double?, val moneda: String?, val comercio: String?,
        val categoria: String?, val tarjeta: String?, val banco: String?,
    )

    /** Textos del aviso: título (tipo + monto), línea con el nombre completo del comercio y detalle al expandirlo. */
    data class Textos(val titulo: String, val linea: String, val detalle: String)

    private fun dinero(monto: Double, moneda: String?): String =
        if (moneda == "USD") "US$" + String.format(java.util.Locale.forLanguageTag("es-CL"), "%,.2f", monto)
        else cl.gastos.app.ui.clpReal(monto)

    /** null si n8n no mandó el movimiento (workflow anterior): entonces se usa el aviso de siempre. */
    internal fun textos(m: Movimiento?, detalle: String?): Textos? {
        val monto = m?.monto?.takeIf { it > 0 } ?: return null
        val comercio = m.comercio?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val plata = dinero(monto, m.moneda)
        val esIngreso = m.tipo == "ingreso"
        val esPago = m.tipo == "pago_tarjeta"
        val esTraspaso = m.tipo == "traspaso"
        val esReembolso = m.tipo == "reembolso"
        val esTransferencia = !esIngreso && !esPago && !esTraspaso && !esReembolso && (m.categoria == "Transferencias" || tipo(detalle) == "transferencia")
        val titulo = when {
            esIngreso -> "💰 Recibiste $plata"
            esPago -> "💳 Pagaste tu tarjeta: $plata"
            esTraspaso -> "🔁 Traspaso entre tus cuentas: $plata"
            esReembolso -> "↩️ Te devolvieron $plata"
            esTransferencia -> "💸 Transferiste $plata"
            else -> "✅ Compra de $plata"
        }
        val lineas = buildList {
            add(when { esIngreso || esReembolso -> "De: $comercio"; esPago || esTraspaso -> comercio; esTransferencia -> "A: $comercio"; else -> "En: $comercio" })
            if (esPago) add("No cuenta como gasto: tus compras con la tarjeta ya están registradas")
            if (esTraspaso) add("No es gasto ni ingreso: la plata sigue siendo tuya")
            m.categoria?.takeIf { it.isNotBlank() && !esIngreso && !esPago && !esTransferencia && !esTraspaso && !esReembolso }?.let { add("Categoría: $it") }
            val tarjeta = m.tarjeta?.takeIf { Regex("""\d{4}""").matches(it) }?.let { "Tarjeta ••$it" }
            val banco = m.banco?.takeIf { it.isNotBlank() && it != "Manual" }
            listOfNotNull(tarjeta, banco).takeIf { it.isNotEmpty() }?.let { add(it.joinToString(" · ")) }
        }
        return Textos(titulo, if (esPago) "No cuenta como gasto" else if (esTraspaso) "No es gasto ni ingreso" else comercio, lineas.joinToString("\n"))
    }

    /** Un movimiento recién guardado, para la animación dentro de la app. tipo: "compra", "ingreso", "transferencia", "pago_tarjeta", "traspaso" o "reembolso". */
    data class Registro(val tipo: String, val detalle: String)

    /**
     * Cada movimiento guardado se publica aquí. La app, si está abierta, muestra un aviso animado y actualiza
     * los datos. (La notificación del sistema no se puede animar: la dibuja Android.)
     */
    val registros = kotlinx.coroutines.flow.MutableSharedFlow<Registro>(extraBufferCapacity = 8)

    private fun tipo(detalle: String?): String = when {
        detalle?.startsWith("Ingreso") == true -> "ingreso"
        detalle?.startsWith("Pago de tarjeta") == true -> "pago_tarjeta"
        detalle?.startsWith("Traspaso") == true -> "traspaso"
        detalle?.startsWith("Devolución") == true -> "reembolso"
        // n8n responde "Comercio · Categoría"; una transferencia enviada termina en "· Transferencias"
        detalle?.startsWith("Transferencia") == true || detalle?.endsWith("· Transferencias") == true -> "transferencia"
        else -> "compra"
    }

    private fun titulo(detalle: String?): String = when (tipo(detalle)) {
        "ingreso" -> "💰 Ingreso registrado"
        "pago_tarjeta" -> "💳 Pago de tarjeta registrado"
        "traspaso" -> "🔁 Traspaso entre tus cuentas"
        "reembolso" -> "↩️ Devolución registrada"
        "transferencia" -> "💸 Transferencia registrada"
        else -> "✅ Compra registrada"
    }

    fun movimientoRegistrado(ctx: Context, captura: Captura, detalle: String?, movimiento: Movimiento? = null) {
        registros.tryEmit(Registro(tipo(detalle), detalle ?: captura.titulo))
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        crearCanal(ctx)
        val abrir = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Con los datos de n8n: el monto en el título y el nombre COMPLETO del local en su propia línea (antes iba
        // "nombre · categoría" en una sola línea y Android lo cortaba con "…"). Sin ellos, el aviso de antes.
        val t = textos(movimiento, detalle)
        val n = NotificationCompat.Builder(ctx, CANAL)
            .setSmallIcon(R.drawable.ic_stat_gastos)
            .setColor(0xFF1C5CAB.toInt())
            .setContentTitle(t?.titulo ?: titulo(detalle))
            .setContentText(t?.linea ?: detalle ?: captura.titulo)
            .setStyle(NotificationCompat.BigTextStyle().bigText(t?.detalle ?: "${detalle ?: ""}\n${captura.texto}".trim()))
            .setContentIntent(abrir)
            // Con el teléfono bloqueado solo se ve "Movimiento registrado", sin monto ni comercio
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(ctx, CANAL).setSmallIcon(R.drawable.ic_stat_gastos)
                    .setContentTitle("Movimiento registrado").setContentText("Desbloquea para ver el detalle").build()
            )
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(captura.id.hashCode(), n) }
    }
}
