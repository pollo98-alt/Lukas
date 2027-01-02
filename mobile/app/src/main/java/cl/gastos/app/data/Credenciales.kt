package cl.gastos.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Claves de conexión de ESTE teléfono (MASVS-STORAGE-1 / MASVS-CRYPTO-2):
 *  - apiKey: X-API-Key del backend en Render.
 *  - tokenNotificaciones / tokenChat: X-Webhook-Token de cada webhook de n8n.
 *
 * No van en el APK (antes iban en BuildConfig y cualquiera con el APK las podía leer). Se escriben una vez
 * en la pantalla "Conexión" y se guardan cifradas con AES-256-GCM, con una clave que vive en el
 * Android Keystore y que nunca sale del teléfono. Tampoco se respaldan (ver res/xml/reglas_respaldo.xml).
 */
object Credenciales {
    data class Claves(val apiKey: String, val tokenNotificaciones: String, val tokenChat: String)

    private const val ALIAS = "mis_gastos_credenciales"
    private const val PREFS = "credenciales"
    private const val LARGO_MINIMO = 16

    @Volatile private var claves: Claves? = null
    private val _configurado = MutableStateFlow(false)
    val configurado: StateFlow<Boolean> = _configurado

    /** Se llama al abrir la app (GastosApp) para que el servicio y el worker tengan las claves. */
    @Synchronized
    fun iniciar(ctx: Context) {
        if (claves != null) return
        val p = prefs(ctx)
        claves = runCatching {
            Claves(
                apiKey = descifrar(p.getString("api_key", null) ?: return@runCatching null),
                tokenNotificaciones = descifrar(p.getString("token_notificaciones", null) ?: return@runCatching null),
                tokenChat = descifrar(p.getString("token_chat", null) ?: return@runCatching null),
            )
        }.getOrNull()   // si la clave del Keystore se perdió (p. ej. tras restaurar el teléfono) hay que volver a escribirlas
        _configurado.value = claves != null
    }

    fun actuales(): Claves? = claves

    /** Mensaje de error si alguna clave está mal escrita; null si se pueden usar. */
    internal fun validar(c: Claves): String? {
        listOf("La clave del servidor" to c.apiKey, "La clave de notificaciones" to c.tokenNotificaciones,
            "La clave del asistente" to c.tokenChat).forEach { (nombre, valor) ->
            if (valor.length < LARGO_MINIMO) return "$nombre debe tener al menos $LARGO_MINIMO caracteres"
            if (valor.any { it.isWhitespace() || it.code < 0x21 || it.code > 0x7e }) return "$nombre tiene caracteres no válidos"
        }
        return null
    }

    /** Valida y guarda. Devuelve un mensaje de error o null si quedó guardado. */
    @Synchronized
    fun guardar(ctx: Context, nuevas: Claves): String? {
        validar(nuevas)?.let { return it }
        prefs(ctx).edit()
            .putString("api_key", cifrar(nuevas.apiKey))
            .putString("token_notificaciones", cifrar(nuevas.tokenNotificaciones))
            .putString("token_chat", cifrar(nuevas.tokenChat))
            .apply()
        claves = nuevas
        _configurado.value = true
        return null
    }

    @Synchronized
    fun borrar(ctx: Context) {
        prefs(ctx).edit().clear().apply()
        claves = null
        _configurado.value = false
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------------------------------------------------------- cifrado con el Android Keystore

    private fun clave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    /**
     * IV (12 bytes, aleatorio, lo genera el Keystore) + texto cifrado con etiqueta GCM, en Base64.
     * También lo usa [Chats] para guardar las conversaciones con el asistente.
     */
    internal fun cifrar(texto: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, clave()) }
        val cifrado = c.doFinal(texto.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv + cifrado, Base64.NO_WRAP)
    }

    internal fun descifrar(guardado: String): String {
        val datos = Base64.decode(guardado, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, clave(), GCMParameterSpec(128, datos, 0, 12))
        return String(c.doFinal(datos, 12, datos.size - 12), Charsets.UTF_8)
    }
}
