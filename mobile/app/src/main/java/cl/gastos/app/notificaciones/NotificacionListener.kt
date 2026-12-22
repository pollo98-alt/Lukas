package cl.gastos.app.notificaciones

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import cl.gastos.app.BuildConfig
import java.security.MessageDigest
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Escucha las notificaciones del teléfono y captura las de compras de Banco Falabella.
 * Requiere que el usuario active "Acceso a notificaciones" para Lukas.
 */
class NotificacionListener : NotificationListenerService() {

    companion object {
        /** Instancia activa (para listar apps con notificaciones desde la pantalla Capturas). */
        @Volatile var activo: NotificacionListener? = null

        /**
         * Palabras que indican un movimiento de dinero. "CLP" y "USD" porque Google Wallet escribe "CLP 5,600 con
         * Débito ••1234" (sin "$" ni la palabra "compra"): sin ellas el pago se descartaba aquí mismo.
         * n8n/comun.test.js comprueba esta lista con avisos reales.
         */
        private val PISTAS_COMPRA = Regex("""\$|\bCLP\b|\bUSD\b|compra|cargo|pago|transacci|transfer|abono|recibiste|giro|giraste|retiro|retiraste|cajero""", RegexOption.IGNORE_CASE)
        private val recientes = LinkedHashMap<String, Long>()

        const val GOOGLE_WALLET = "com.google.android.apps.walletnfcrel"
        /** La app de Banco Falabella Chile se llama internamente "cl.android" (no contiene "falabella"). */
        const val BANCO_FALABELLA = "cl.android"
        /** App de BancoEstado (la hace la empresa Veritran). Debe coincidir con BANCO_ESTADO de n8n/comun.js. */
        const val BANCO_ESTADO = "net.veritran.becl.prod"
        /** App de Banco Ripley Chile. Debe coincidir con BANCO_RIPLEY de n8n/comun.js. */
        const val BANCO_RIPLEY = "cl.bancoripley.appbanco"

        /**
         * Otras apps de Falabella: solo con prefijo de Falabella. Antes bastaba con que el nombre *contuviera*
         * "falabella" y cualquier app (p. ej. "com.x.falabella") podía inventar movimientos.
         * Debe coincidir con PREFIJO_FALABELLA de n8n/comun.js (un test lo comprueba).
         */
        private val PREFIJO_FALABELLA = Regex("""^(com|cl)\.(banco)?falabella(\.|$)""", RegexOption.IGNORE_CASE)

        /** ¿Es Banco Falabella, BancoEstado, Banco Ripley, Google Wallet, otra app de Falabella o una app agregada en local.properties? */
        /** La app de la TIENDA Falabella solo manda publicidad (igual que PAQUETES_EXCLUIDOS de n8n/comun.js). */
        private val EXCLUIDOS = setOf("com.falabella.falabellaApp")

        fun esPaqueteBanco(paquete: String): Boolean {
            if (paquete in EXCLUIDOS) return false
            val extra = BuildConfig.PAQUETES_BANCO.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            return paquete == BANCO_FALABELLA || paquete == GOOGLE_WALLET || paquete == BANCO_ESTADO ||
                paquete == BANCO_RIPLEY ||
                PREFIJO_FALABELLA.containsMatchIn(paquete) || paquete in extra
        }

        /** Al conectarse revisa avisos de hasta 3 días que sigan en la barra (por si llegaron antes de dar el permiso). */
        private const val VENTANA_PENDIENTES_MS = 3L * 24 * 3600 * 1000

        /** Evita capturar dos veces la misma notificación cuando la app la actualiza o la repite. */
        @Synchronized
        private fun esRepetida(huella: String, ahora: Long): Boolean {
            recientes.entries.removeAll { ahora - it.value > 2 * 60_000 }
            if (recientes.containsKey(huella)) return true
            recientes[huella] = ahora
            return false
        }

        private fun sha256(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    override fun onListenerConnected() {
        activo = this
        AlmacenCapturas.iniciar(this)
        // Captura avisos que ya estaban en la barra (llegaron antes del permiso o de una actualización de la app).
        // No duplica: el id incluye la hora del aviso y n8n/Supabase ignoran ids repetidos.
        val limite = System.currentTimeMillis() - VENTANA_PENDIENTES_MS
        runCatching { activeNotifications }.getOrNull()
            ?.filter { it.postTime >= limite }
            ?.forEach { runCatching { procesar(it) } }
        EnvioWorker.programar(this)   // envía lo nuevo y reintenta lo que haya quedado pendiente
    }

    override fun onListenerDisconnected() {
        activo = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        runCatching { procesar(sbn) }   // un aviso raro nunca debe cerrar la app
    }

    private fun procesar(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || !esPaqueteBanco(sbn.packageName)) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val ex = n.extras
        val titulo = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val texto = listOfNotNull(
            ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                ?: ex.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n"),
        ).joinToString("\n").trim()

        if (texto.isEmpty() || !PISTAS_COMPRA.containsMatchIn("$titulo $texto")) return
        if (esRepetida(sha256("${sbn.packageName}|$titulo|$texto"), System.currentTimeMillis())) return

        val captura = Captura(
            id = "notif:" + sha256("${sbn.packageName}|$titulo|$texto|${sbn.postTime}").take(32),
            paquete = sbn.packageName,
            titulo = titulo,
            texto = texto,
            recibidaEn = OffsetDateTime.ofInstant(Instant.ofEpochMilli(sbn.postTime), ZoneId.systemDefault()).toString(),
        )
        if (AlmacenCapturas.agregar(this, captura)) {
            EnvioWorker.programar(this)
        }
    }



    /** Paquetes con notificaciones visibles ahora mismo (para descubrir el nombre de la app del banco). */
    fun paquetesActivos(): List<String> =
        runCatching { activeNotifications.map { it.packageName }.distinct().sorted() }.getOrDefault(emptyList())
}
