package cl.gastos.app.data

import android.content.Context

/**
 * Conversaciones con el asistente guardadas EN EL TELÉFONO (no en un servidor: no tiene costo).
 * Máximo [MAXIMO] conversaciones. Se guardan cifradas con la misma clave del Android Keystore que protege las
 * claves de conexión, porque hablan de tus gastos. No se respaldan (igual que las credenciales).
 */
object Chats {
    const val MAXIMO = 2
    /** Mensajes que se guardan por conversación (a la IA solo se le mandan los últimos 10 igual). */
    private const val MAX_MENSAJES = 60
    private const val PREFS = "chats"

    data class MensajeGuardado(val rol: String, val texto: String)
    data class Guardado(val activo: Int = 0, val chats: List<List<MensajeGuardado>> = List(MAXIMO) { emptyList() })

    private val gson = com.google.gson.Gson()
    @Volatile private var app: Context? = null

    fun iniciar(ctx: Context) {
        app = ctx.applicationContext
    }

    /** Lee las conversaciones guardadas (vacías si no hay o si no se pudieron descifrar). */
    fun leer(): Guardado {
        val ctx = app ?: return Guardado()
        val texto = prefs(ctx).getString("datos", null) ?: return Guardado()
        return runCatching {
            val g = gson.fromJson(Credenciales.descifrar(texto), Guardado::class.java)
            // Siempre exactamente MAXIMO conversaciones y un índice válido, aunque el archivo venga raro
            val chats = (g.chats.orEmpty() + List(MAXIMO) { emptyList<MensajeGuardado>() }).take(MAXIMO)
                .map { lista -> lista.orEmpty().filter { (it.rol == "usuario" || it.rol == "ia") && it.texto.isNotBlank() } }
            Guardado(g.activo.coerceIn(0, MAXIMO - 1), chats)
        }.getOrDefault(Guardado())
    }

    fun guardar(g: Guardado) {
        val ctx = app ?: return
        val recortado = g.copy(chats = g.chats.map { it.takeLast(MAX_MENSAJES) })
        runCatching { prefs(ctx).edit().putString("datos", Credenciales.cifrar(gson.toJson(recortado))).apply() }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
