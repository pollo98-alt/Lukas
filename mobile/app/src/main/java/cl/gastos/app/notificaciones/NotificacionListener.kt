package cl.gastos.app.notificaciones

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import cl.gastos.app.BuildConfig
import cl.gastos.app.data.Sesion
import java.security.MessageDigest
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Escucha las notificaciones del teléfono y captura los movimientos que avisan los bancos y billeteras de BANCOS.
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
         * Bancos y billeteras que Lukas escucha: nombre interno de la app → nombre visible. Lista cerrada: ninguna
         * otra app puede registrar movimientos. Debe ser igual a BANCOS de n8n/comun.js (un test lo comprueba).
         */
        val BANCOS: Map<String, String> = mapOf(
            BANCO_FALABELLA to "Banco Falabella",
            GOOGLE_WALLET to "Google Wallet",
            BANCO_ESTADO to "BancoEstado",
            "cl.bancoestado.cirrus.prod" to "Rutpay BancoEstado",
            BANCO_RIPLEY to "Banco Ripley",
            "cl.bancochile.mi_banco" to "Banco de Chile",
            "cl.bancochile.mi_edwards" to "Banco Edwards",
            "cl.santander.smartphone" to "Santander",
            "cl.bci.app.personas" to "Bci",
            "cl.bci.sismo.mach" to "MACH",
            "cl.bci.ssff" to "Lider Bci",
            "com.konylabs.ItauMobileBank" to "Itaú",
            "cl.itau.itu" to "itu (Itaú)",
            "cl.scotiabank.go" to "Scotiabank",
            "com.sec.retail" to "Banco Security",
            "cl.bice.apppersonas" to "Banco BICE",
            "cl.bconsorcio.bmoderno" to "Banco Consorcio",
            "com.internacionalcl.app" to "Banco Internacional",
            "com.coopeuchapp" to "Coopeuch",
            "cl.coopeuchdale" to "Dale Coopeuch",
            "com.krealo.tenpo" to "Tenpo",
            "com.mercadopago.wallet" to "Mercado Pago",
            "air.PrexChile" to "Prex",
            "paytechholding.prepagolosheroes" to "Los Héroes Prepago",
            "cl.tapp" to "Tapp",
            "com.global66.cards" to "Global66",
            "com.cencosud.cencopay" to "CencoPay",
            "cl.abcdin.tarjetaabc" to "Tarjeta abc",
        )

        /** Nombre visible de la app que avisó (si no se conoce, su nombre interno). */
        fun nombreApp(paquete: String): String = BANCOS[paquete] ?: paquete

        /**
         * Otras apps de Falabella: solo con prefijo de Falabella. Antes bastaba con que el nombre *contuviera*
         * "falabella" y cualquier app (p. ej. "com.x.falabella") podía inventar movimientos.
         * Debe coincidir con PREFIJO_FALABELLA de n8n/comun.js (un test lo comprueba).
         */
        private val PREFIJO_FALABELLA = Regex("""^(com|cl)\.(banco)?falabella(\.|$)""", RegexOption.IGNORE_CASE)

        /** La app de la TIENDA Falabella solo manda publicidad (igual que PAQUETES_EXCLUIDOS de n8n/comun.js). */
        private val EXCLUIDOS = setOf("com.falabella.falabellaApp")

        /** ¿Es una app de BANCOS, otra app de Falabella o una agregada en local.properties? */
        fun esPaqueteBanco(paquete: String): Boolean {
            if (paquete in EXCLUIDOS) return false
            val extra = BuildConfig.PAQUETES_BANCO.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            return paquete in BANCOS || PREFIJO_FALABELLA.containsMatchIn(paquete) || paquete in extra
        }

        /** Al conectarse revisa avisos de hasta 3 días que sigan en la barra (por si llegaron antes de dar el permiso). */
        private const val VENTANA_PENDIENTES_MS = 3L * 24 * 3600 * 1000

        /** Desde cuándo se toman esos avisos. Los de antes de que entrara la persona actual son compras de otra. */
        internal fun avisosDesde(ahora: Long, entroEstaPersona: Long): Long =
            maxOf(ahora - VENTANA_PENDIENTES_MS, entroEstaPersona)

        /**
         * Evita capturar dos veces la misma notificación. Si el banco actualiza el MISMO aviso (igual [clave]) se
         * ignora por 2 minutos. Si es OTRO aviso con el mismo texto, solo por 20 segundos: dos cafés iguales comprados
         * con un minuto de diferencia son dos compras (antes se contaba una).
         */
        @Synchronized
        internal fun esRepetida(huella: String, clave: String, ahora: Long): Boolean {
            recientes.entries.removeAll { ahora - it.value > 2 * 60_000 }
            val mismoAviso = recientes.containsKey("$huella|$clave")
            val otroIgual = recientes[huella]?.let { ahora - it <= 20_000 } ?: false
            if (mismoAviso || otroIgual) return true
            recientes[huella] = ahora
            recientes["$huella|$clave"] = ahora
            return false
        }

        private fun tienePermiso(ctx: Context) =
            ctx.packageName in NotificationManagerCompat.getEnabledListenerPackages(ctx)

        /**
         * Android a veces desconecta la lectura de avisos (ahorro de batería, actualización de la app). Con el permiso
         * dado, pide que la vuelva a conectar. Devuelve false si falta el permiso (eso solo lo puede dar el usuario).
         */
        fun asegurarConexion(ctx: Context): Boolean {
            if (!tienePermiso(ctx)) return false
            if (activo == null) runCatching { requestRebind(ComponentName(ctx, NotificacionListener::class.java)) }
            return true
        }

        private fun sha256(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    override fun onListenerConnected() {
        activo = this
        AlmacenCapturas.iniciar(this)
        // Captura avisos que ya estaban en la barra (llegaron antes del permiso o de una actualización de la app).
        // No duplica: el id incluye la hora del aviso y n8n/Supabase ignoran ids repetidos.
        val limite = avisosDesde(System.currentTimeMillis(), Sesion.desde())
        runCatching { activeNotifications }.getOrNull()
            ?.filter { it.postTime >= limite }
            ?.forEach { runCatching { procesar(it) } }
        EnvioWorker.programar(this)   // envía lo nuevo y reintenta lo que haya quedado pendiente
    }

    override fun onListenerDisconnected() {
        activo = null
        asegurarConexion(this)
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
        if (esRepetida(sha256("${sbn.packageName}|$titulo|$texto"), sbn.key, System.currentTimeMillis())) return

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
