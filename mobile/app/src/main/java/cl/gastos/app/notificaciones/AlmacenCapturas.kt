package cl.gastos.app.notificaciones

import android.content.Context
import android.util.AtomicFile
import cl.gastos.app.data.Credenciales
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.time.OffsetDateTime

/**
 * Notificación capturada. estado:
 *  - pendiente  : aún no llega a n8n (sin internet, n8n caído…)
 *  - guardada   : n8n/IA la reconoció como compra y quedó en Supabase
 *  - unida      : otro aviso ya había registrado la misma compra (cuenta una vez)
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

/**
 * Cola persistente en un archivo JSON (pocas capturas al día: no necesita base de datos local).
 * Va cifrada con la clave del Android Keystore, porque guarda el texto de los avisos del banco.
 */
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
            // La versión anterior la guardaba sin cifrar: se vuelve a escribir cifrada de inmediato
            if (runCatching { sinCifrar(archivo!!.readText()) }.getOrDefault(false)) runCatching { guardar(_capturas.value) }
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

    /** Entró otra persona en este teléfono: los avisos pendientes de la anterior no deben quedar en su cuenta. */
    fun vaciar(ctx: Context) = synchronized(lock) {
        iniciar(ctx)
        guardar(emptyList())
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
            salida.write(codificar(gson.toJson(final), Credenciales::cifrar).toByteArray(Charsets.UTF_8))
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
            gson.fromJson<List<Captura>>(decodificar(String(af.readFully(), Charsets.UTF_8), ::descifrarConReintento), tipo).orEmpty()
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

    /** El Keystore a veces falla un instante: se intenta 3 veces antes de dar el archivo por dañado. */
    private fun descifrarConReintento(texto: String): String {
        repeat(2) { runCatching { return Credenciales.descifrar(texto) }; Thread.sleep(150) }
        return Credenciales.descifrar(texto)
    }

    private const val MARCA = "v1:"

    /** Si el teléfono no puede cifrar en ese momento, se guarda igual: perder una compra es peor. Se cifra al próximo guardado. */
    internal fun codificar(json: String, cifrar: (String) -> String): String =
        runCatching { MARCA + cifrar(json) }.getOrDefault(json)

    internal fun decodificar(texto: String, descifrar: (String) -> String): String =
        if (texto.startsWith(MARCA)) descifrar(texto.removePrefix(MARCA)) else texto

    internal fun sinCifrar(texto: String): Boolean = texto.isNotBlank() && !texto.startsWith(MARCA)

    /** Avisos que llevan más de un día sin poder enviarse o leerse: hay que mostrarlos, no solo reintentar en silencio. */
    fun porRevisar(lista: List<Captura>, ahora: OffsetDateTime = OffsetDateTime.now()): List<Captura> = lista.filter { c ->
        c.estado == "pendiente" && runCatching { OffsetDateTime.parse(c.recibidaEn).isBefore(ahora.minusHours(24)) }.getOrDefault(false)
    }

    /** Todas las pendientes (nunca se borran) y las [max] más recientes del resto, en el mismo orden. */
    internal fun recortar(lista: List<Captura>, max: Int): List<Captura> {
        val resto = lista.filter { it.estado != "pendiente" }.take(max).map { it.id }.toSet()
        return lista.filter { it.estado == "pendiente" || it.id in resto }
    }
}
