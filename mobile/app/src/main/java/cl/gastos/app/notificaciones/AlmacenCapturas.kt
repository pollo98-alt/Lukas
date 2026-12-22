package cl.gastos.app.notificaciones

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Notificación capturada. estado:
 *  - pendiente  : aún no llega a n8n (sin internet, n8n caído…)
 *  - guardada   : n8n/IA la reconoció como compra y quedó en Supabase
 *  - descartada : n8n/IA dijo que no era una compra
 */
data class Captura(
    val id: String,
    val paquete: String,
    val titulo: String,
    val texto: String,
    val recibidaEn: String,
    val estado: String = "pendiente",
    val intentos: Int = 0,
    val detalle: String? = null,
)

/** Cola persistente en un archivo JSON (pocas capturas al día: no necesita base de datos local). */
object AlmacenCapturas {
    private const val MAX_HISTORIAL = 200
    private val gson = Gson()
    private val tipo = object : TypeToken<List<Captura>>() {}.type
    private val lock = Any()
    private var archivo: File? = null

    private val _capturas = MutableStateFlow<List<Captura>>(emptyList())
    val capturas: StateFlow<List<Captura>> = _capturas

    fun iniciar(ctx: Context) {
        synchronized(lock) {
            if (archivo != null) return
            archivo = File(ctx.applicationContext.filesDir, "capturas.json")
            _capturas.value = leer()
        }
    }

    fun agregar(ctx: Context, c: Captura): Boolean = synchronized(lock) {
        iniciar(ctx)
        val actual = _capturas.value
        if (actual.any { it.id == c.id }) return false
        guardar(listOf(c) + actual)
        true
    }

    fun pendientes(ctx: Context): List<Captura> = synchronized(lock) {
        iniciar(ctx)
        _capturas.value.filter { it.estado == "pendiente" }
    }

    fun actualizar(ctx: Context, id: String, cambio: (Captura) -> Captura) = synchronized(lock) {
        iniciar(ctx)
        guardar(_capturas.value.map { if (it.id == id) cambio(it) else it })
    }

    private fun guardar(lista: List<Captura>) {
        // Las pendientes nunca se borran; del resto se guarda solo el historial reciente
        val final = recortar(lista, MAX_HISTORIAL)
        // Escritura atómica: se escribe un archivo nuevo y recién al terminar reemplaza al anterior. Antes se
        // escribía encima; si Android cerraba la app a mitad de camino, el archivo quedaba roto, se leía como
        // vacío y se perdían las compras que aún no llegaban a n8n.
        val af = AtomicFile(archivo!!)
        val salida = af.startWrite()
        try {
            salida.write(gson.toJson(final).toByteArray(Charsets.UTF_8))
            af.finishWrite(salida)
        } catch (e: Exception) {
            af.failWrite(salida)
            throw e
        }
        _capturas.value = final
    }

    private fun leer(): List<Captura> {
        val f = archivo!!
        val af = AtomicFile(f)   // si quedó una escritura a medias, AtomicFile recupera la última versión completa
        return try {
            gson.fromJson<List<Captura>>(String(af.readFully(), Charsets.UTF_8), tipo).orEmpty()
                // Gson puede dejar campos en null si el archivo viene raro
                .filter { c -> runCatching { c.id.isNotBlank() && c.estado.isNotBlank() }.getOrDefault(false) }
        } catch (e: java.io.FileNotFoundException) {
            emptyList()   // primera vez: aún no hay capturas
        } catch (e: Exception) {
            // Archivo dañado: se aparta (no se sobrescribe) para no perder lo que tenía y se empieza de cero
            runCatching { f.copyTo(File(f.parentFile, "capturas.danado.json"), overwrite = true) }
            emptyList()
        }
    }

    /** Todas las pendientes (nunca se borran) y las [max] más recientes del resto, en el mismo orden. */
    internal fun recortar(lista: List<Captura>, max: Int): List<Captura> {
        val resto = lista.filter { it.estado != "pendiente" }.take(max).map { it.id }.toSet()
        return lista.filter { it.estado == "pendiente" || it.id in resto }
    }
}
