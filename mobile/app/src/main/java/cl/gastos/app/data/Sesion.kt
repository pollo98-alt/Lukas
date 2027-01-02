package cl.gastos.app.data

import android.content.Context
import cl.gastos.app.notificaciones.AlmacenCapturas
import cl.gastos.app.notificaciones.EnvioWorker
import cl.gastos.app.widget.WidgetSaldo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

/** Comprobante de identidad que entrega Google; el servidor lo revisa. */
data class EntradaGoogle(val idToken: String)

/** Claves de este teléfono, creadas por el servidor al entrar. La persona nunca las ve. */
data class ClavesSesion(val usuarioId: Int, val nombre: String, val apiKey: String, val tokenNotificaciones: String, val tokenChat: String)

data class Persona(val id: Int, val nombre: String, val correo: String?, val vinculada: Boolean, val conAcceso: Boolean) {
    val dueno: Boolean get() = id == 1
    /** "maria_jose" → "Maria Jose" */
    val nombreVisible: String get() = nombre.split('_').filter { it.isNotBlank() }.joinToString(" ") { p -> p.replaceFirstChar { it.uppercase() } }
    val situacion: String get() = when {
        dueno -> "Dueño"
        vinculada && conAcceso -> "Entra con Google"
        correo != null && conAcceso -> "Usa claves; ya puede entrar con Google"
        correo != null -> "Autorizada, aún no entra"
        conAcceso -> "Usa claves; agrega su Gmail"
        else -> "Sin acceso"
    }
}

data class NuevaPersona(val nombre: String, val correo: String)
data class CambioCorreo(val correo: String)

interface EntradaApi {
    @POST("api/entrar")
    suspend fun entrar(@Body body: EntradaGoogle): ClavesSesion

    /** De quién es una clave, antes de usarla en este teléfono. */
    @GET("api/yo")
    suspend fun deQuien(@Header("X-API-Key") apiKey: String): Persona
}

interface PersonasApi {
    @GET("api/yo")
    suspend fun yo(): Persona

    @POST("api/yo/google")
    suspend fun vincular(@Body body: EntradaGoogle): retrofit2.Response<Unit>

    @GET("api/personas")
    suspend fun listar(): List<Persona>

    @POST("api/personas")
    suspend fun agregar(@Body body: NuevaPersona)

    @PUT("api/personas/{id}/correo")
    suspend fun cambiarCorreo(@Path("id") id: Int, @Body body: CambioCorreo): retrofit2.Response<Unit>

    @DELETE("api/personas/{id}/acceso")
    suspend fun quitarAcceso(@Path("id") id: Int): retrofit2.Response<Unit>
}

/**
 * Entrar y salir de la cuenta en este teléfono. Guarda solo el número de usuario, para notar si después entra otra
 * persona y borrar lo que la anterior dejó aquí.
 */
object Sesion {
    /** Un motivo que se le puede mostrar a la persona tal cual. */
    class Falla(mensaje: String) : Exception(mensaje)

    private var app: Context? = null
    private val turno = Mutex()
    private val _cambios = MutableStateFlow(0)
    /** Sube cada vez que alguien entra o sale: las pantallas parten de cero, sin nada de la persona anterior. */
    val cambios: StateFlow<Int> = _cambios

    fun iniciar(ctx: Context) { app = ctx.applicationContext }

    private fun prefs() = app?.getSharedPreferences("sesion", Context.MODE_PRIVATE)
    private fun anterior(): Int? = prefs()?.getInt("usuario", 0)?.takeIf { it > 0 }
    private fun recordar(usuario: Int) { prefs()?.edit()?.putInt("usuario", usuario)?.apply() }

    /** Cuándo entró la persona actual, si antes usaba Lukas aquí otra (0 = nadie más). */
    fun desde(): Long = prefs()?.getLong("desde", 0) ?: 0

    /** true = este teléfono tenía datos de otra persona (si no se sabe de quién eran, se conservan). */
    internal fun cambioDePersona(anterior: Int?, nuevo: Int): Boolean = anterior != null && anterior != nuevo

    /** Cambia el comprobante de Google por las claves de este teléfono. */
    suspend fun entrarConGoogle(ctx: Context, idToken: String) = entrar(ctx) { ApiClient.entrada.entrar(EntradaGoogle(idToken)) }

    /** Respaldo: claves pegadas a mano. Antes de guardarlas pregunta al servidor de quién son. */
    suspend fun entrarConClaves(ctx: Context, c: Credenciales.Claves) {
        Credenciales.validar(c)?.let { throw Falla(it) }
        entrar(ctx) {
            val p = try {
                ApiClient.entrada.deQuien(c.apiKey)
            } catch (e: retrofit2.HttpException) {
                throw if (e.code() == 401) Falla("La clave del servidor no es correcta o fue anulada") else e
            }
            ClavesSesion(p.id, p.nombre, c.apiKey, c.tokenNotificaciones, c.tokenChat)
        }
    }

    /**
     * No se corta a medias (NonCancellable): cuando el servidor responde ya anuló las claves anteriores, así que las
     * nuevas se guardan aunque se gire el teléfono o Lukas se bloquee mientras tanto. Un intento a la vez.
     */
    private suspend fun entrar(ctx: Context, pedir: suspend () -> ClavesSesion) = withContext(NonCancellable + Dispatchers.IO) {
        turno.withLock {
            // Teléfonos que ya usaban claves antes de esta versión: se pregunta de quién eran, antes de que se anulen
            val antes = anterior() ?: Credenciales.actuales()?.let { runCatching { ApiClient.entrada.deQuien(it.apiKey).id }.getOrNull() }
            val c = pedir()
            // Antes de guardar las claves nuevas: lo pendiente de la otra persona no debe enviarse con ellas
            if (cambioDePersona(antes, c.usuarioId)) borrarLoDeLaPersona(ctx)
            Credenciales.guardar(ctx, Credenciales.Claves(c.apiKey, c.tokenNotificaciones, c.tokenChat))?.let { throw Falla(it) }
            recordar(c.usuarioId)
            _cambios.update { it + 1 }
            EnvioWorker.programar(ctx)   // envía lo que haya quedado pendiente
        }
    }

    private fun borrarLoDeLaPersona(ctx: Context) {
        prefs()?.edit()?.putLong("desde", System.currentTimeMillis())?.apply()   // ver NotificacionListener.avisosDesde
        AlmacenCapturas.vaciar(ctx)
        Chats.guardar(Chats.Guardado())
        Metas.vaciar()
        Preferencias.olvidarAlertas(ctx)
        WidgetSaldo.vaciar()
    }

    /** Cierra la sesión en este teléfono. Los avisos pendientes quedan, por si vuelve a entrar la misma persona. */
    fun cerrar(ctx: Context) {
        Credenciales.borrar(ctx)
        WidgetSaldo.vaciar()
        _cambios.update { it + 1 }
    }

    suspend fun yo(): Persona = ApiClient.personas.yo().also { recordar(it.id) }

    /** El servidor explica el motivo en {"error": "..."}; si no, un texto según lo que pasó. */
    fun explicar(e: Throwable): String = when (e) {
        is Falla -> e.message!!
        is retrofit2.HttpException -> motivo(runCatching { e.response()?.errorBody()?.string() }.getOrNull()) ?: "El servidor respondió ${e.code()}"
        is java.net.UnknownHostException -> "No hay conexión a internet"
        is java.io.IOException -> "El servidor no respondió. Intenta de nuevo en un minuto"
        else -> "No se pudo completar. Intenta de nuevo"
    }

    /** El servidor ya no acepta la clave de este teléfono: se entró en otro o se quitó el acceso. */
    fun cerrada(e: Throwable): Boolean = e is retrofit2.HttpException && e.code() == 401

    internal fun motivo(cuerpo: String?): String? = runCatching {
        com.google.gson.JsonParser.parseString(cuerpo).asJsonObject.get("error").asString.takeIf { it.isNotBlank() }
    }.getOrNull()
}

/** Las respuestas sin contenido llegan como Response: un error del servidor se trata igual que en el resto. */
fun retrofit2.Response<Unit>.exigirExito() { if (!isSuccessful) throw retrofit2.HttpException(this) }
