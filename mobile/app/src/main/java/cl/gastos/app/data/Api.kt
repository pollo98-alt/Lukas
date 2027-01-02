package cl.gastos.app.data

import cl.gastos.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*

// ---------- Modelos (espejo de los records del backend) ----------
data class GastoCategoria(
    val categoria: String,
    val total: Double,
    val cantidad: Int,
    val porcentaje: Double,
    val totalMesAnterior: Double?,
    val presupuesto: Double?,
    val esEsencial: Boolean,
    val presupuestoSugerido: Double? = null,
)

data class GastoComercio(val comercio: String, val total: Double, val cantidad: Int)

data class ResumenMes(
    val mes: String,
    val total: Double,
    val totalMesAnterior: Double,
    val variacionPct: Double?,
    val proyeccionCierre: Double,
    val cantidadTransacciones: Int,
    val porCategoria: List<GastoCategoria>?,
    val topComercios: List<GastoComercio>?,
    // Dinero recibido por transferencias / abonos
    val totalIngresos: Double?,
    val ingresosMesAnterior: Double?,
    val balance: Double?,
    val ingresosPorRemitente: List<GastoComercio>?,
    val cantidadCompras: Int? = null,
    val cantidadTransferencias: Int? = null,
)

data class Recomendacion(
    val tipo: String,
    val nivel: String,
    val titulo: String,
    val mensaje: String,
    val ahorroPotencialMensual: Double,
)

data class Transaccion(
    val id: Long,
    val fecha: String,
    val monto: Double,
    val moneda: String,
    val comercio: String,
    val categoria: String?,
    val tarjeta: String?,
    val tipo: String?,      // "gasto", "ingreso", "pago_tarjeta", "traspaso" (cuentas propias) o "reembolso" (devolución)
    val nombre: String? = null,   // nombre limpio para mostrar ("Uber" en vez de "PAYU UBER TRIP SANTIAGO CHL")
    val origen: String? = null,   // "notificacion", "gmail", "comprobante" o "manual"
    val reembolsado: Double? = null,       // cuánto te devolvieron de esta compra
    val reembolsoDe: Long? = null,         // la compra que devuelve este reembolso
    val posibleDuplicadoDe: Long? = null,  // se parece a este otro movimiento: la app pregunta
    val avisosUnidos: Int = 0,             // avisos que eran esta misma compra
    val tipoOriginal: String? = null,      // el tipo con que llegó, si lo cambiaste a mano
) {
    val esIngreso: Boolean get() = tipo == "ingreso"
    /** Pago de la tarjeta de crédito: se muestra, pero no es gasto (sus compras ya se contaron). */
    val esPagoTarjeta: Boolean get() = tipo == "pago_tarjeta"
    /** Lo único que suma al gasto del día o del mes. */
    val esGasto: Boolean get() = tipo == null || tipo == "gasto"
    val esTraspaso: Boolean get() = tipo == "traspaso"
    val esReembolso: Boolean get() = tipo == "reembolso"
    /** Lo que de verdad gastaste: el monto menos lo que te devolvieron. 0 si no es un gasto. */
    val gastoNeto: Double get() = if (esGasto) (monto - (reembolsado ?: 0.0)).coerceAtLeast(0.0) else 0.0
    /** Agregado a mano en la app: es el único tipo de movimiento que se puede borrar. */
    val esManual: Boolean get() = origen == "manual"
    val esTransferencia: Boolean get() = categoria == "Transferencias"
    val nombreVisible: String get() = nombre?.takeIf { it.isNotBlank() } ?: comercio
}

/** Cambios de tipo que tienen sentido para un movimiento (los mismos que acepta el servidor), con su texto. */
fun opcionesDeTipo(t: Transaccion): List<Pair<String, String>> = when (t.tipoOriginal ?: t.tipo ?: "gasto") {
    "gasto" -> listOf("gasto", "traspaso")
    "ingreso", "reembolso" -> listOf("ingreso", "traspaso", "reembolso")
    "traspaso" -> listOf("gasto", "ingreso", "traspaso")
    else -> emptyList()
}.filter { it != (t.tipo ?: "gasto") }.map {
    it to when (it) {
        "traspaso" -> "🔁 Es un traspaso entre mis cuentas"
        "reembolso" -> "↩️ Es la devolución de una compra"
        "ingreso" -> "💰 Es un ingreso"
        else -> "💸 Es un gasto"
    }
}

/** Tu dinero, estimado: el monto que indicaste más ingresos y menos gastos registrados desde entonces. */
data class Saldo(
    val configurado: Boolean,
    val base: Double?,
    val desde: String?,
    val ingresos: Double,
    val gastos: Double,
    val saldo: Double?,
)

data class CambioSaldo(val monto: Double)

data class CambioMonto(val monto: Double)

data class CambioTipo(val tipo: String)

/** Respuesta a "¿Es la misma compra?". */
data class RespuestaDuplicado(val misma: Boolean)

/** Movimiento agregado a mano (efectivo, transferencias que no avisan). fecha: ISO con zona; null = ahora. */
data class NuevoMovimiento(val tipo: String, val monto: Long, val comercio: String, val categoria: String?, val fecha: String?)

data class Categoria(val nombre: String, val presupuestoMensual: Double?, val esEsencial: Boolean)

data class CambioCategoria(val categoria: String)

/** Respuesta al cambiar una categoría: si la app aprendió la categoría de ese comercio y cuántas compras corrigió. */
data class CategoriaCambiada(val aprendida: String? = null, val corregidas: Int = 0)

/** Aviso que se muestra después de cambiar una categoría a mano. */
fun mensajeAprendizaje(comercio: String?, r: CategoriaCambiada?): String {
    val nombre = comercio?.trim()?.takeIf { it.isNotEmpty() } ?: "este comercio"
    val cat = r?.aprendida ?: return "Listo. Si cambias otra compra de $nombre a la misma categoría, Lukas lo aprende"
    val anteriores = when (r.corregidas) {
        0 -> ""
        1 -> " (corregí 1 compra anterior)"
        else -> " (corregí ${r.corregidas} compras anteriores)"
    }
    return "Aprendido: las compras de $nombre irán en $cat$anteriores"
}

/** null = quitar el presupuesto. */
data class CambioPresupuesto(val presupuestoMensual: Double?)

// ---------- Endpoints ----------
interface GastosApi {
    @GET("api/resumen")
    suspend fun resumen(@Query("mes") mes: String? = null): ResumenMes

    @GET("api/recomendaciones")
    suspend fun recomendaciones(@Query("mes") mes: String? = null): List<Recomendacion>

    @GET("api/transacciones")
    suspend fun transacciones(@Query("mes") mes: String? = null, @Query("pagosTarjeta") pagosTarjeta: Boolean = true,
                              @Query("traspasos") traspasos: Boolean = true): List<Transaccion>

    @GET("api/categorias")
    suspend fun categorias(): List<Categoria>

    @GET("api/historial")
    suspend fun historial(@Query("mes") mes: String? = null, @Query("meses") meses: Int = 6): List<HistorialMes>

    @PUT("api/categorias/{nombre}/presupuesto")
    suspend fun cambiarPresupuesto(@Path("nombre") nombre: String, @Body body: CambioPresupuesto)

    @PATCH("api/transacciones/{id}/categoria")
    suspend fun cambiarCategoria(@Path("id") id: Long, @Body body: CambioCategoria): CategoriaCambiada

    @PATCH("api/transacciones/{id}/monto")
    suspend fun corregirMonto(@Path("id") id: Long, @Body body: CambioMonto)

    @PATCH("api/transacciones/{id}/tipo")
    suspend fun cambiarTipo(@Path("id") id: Long, @Body body: CambioTipo)

    @POST("api/transacciones/{id}/duplicado")
    suspend fun resolverDuplicado(@Path("id") id: Long, @Body body: RespuestaDuplicado)

    @POST("api/transacciones/{id}/separar")
    suspend fun separar(@Path("id") id: Long)

    @POST("api/transacciones")
    suspend fun agregarMovimiento(@Body body: NuevoMovimiento)

    @DELETE("api/transacciones/{id}")
    suspend fun borrarMovimiento(@Path("id") id: Long)

    @GET("api/saldo")
    suspend fun saldo(): Saldo

    @PUT("api/saldo")
    suspend fun fijarSaldo(@Body body: CambioSaldo): Saldo

    /** Última versión publicada de la app (204 = ninguna). Ver Actualizador. */
    @GET("api/app/version")
    suspend fun versionApp(): retrofit2.Response<VersionApp>
}

data class HistorialMes(val mes: String, val gastos: Double, val ingresos: Double)

object ApiClient {
    private val conClave: Retrofit by lazy {
        val http = Red.http.newBuilder()
            // La clave se lee en cada petición: si se cambia en "Conexión" no hay que reiniciar la app
            .addInterceptor { chain ->
                val clave = Credenciales.actuales()?.apiKey ?: throw SinCredencialesException()
                chain.proceed(chain.request().newBuilder().header("X-API-Key", clave).build())
            }
            .build()
        retrofit(http)
    }
    val api: GastosApi by lazy { conClave.create(GastosApi::class.java) }
    val personas: PersonasApi by lazy { conClave.create(PersonasApi::class.java) }
    /** Entrar con Google: todavía no hay claves que mandar. */
    val entrada: EntradaApi by lazy { retrofit(Red.http).create(EntradaApi::class.java) }

    private fun retrofit(http: okhttp3.OkHttpClient): Retrofit {
        // Retrofit exige que la URL termine en "/": sin esto la app se cerraba al iniciar
        val base = BuildConfig.API_URL.trim().let { if (it.endsWith("/")) it else "$it/" }
        return Retrofit.Builder()
            .baseUrl(base)
            .client(http)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }
}

/** Asistente IA: la app le pregunta a Gemini (vía el workflow "Gastos - Asistente IA" de n8n). */
object ChatCliente {
    private val gson = com.google.gson.Gson()
    private val JSON = "application/json".toMediaType()

    private val url: String
        get() = BuildConfig.N8N_CHAT_URL.ifBlank {
            BuildConfig.N8N_WEBHOOK_URL.replace("gastos-notificacion", "gastos-chat")
        }

    data class Turno(val rol: String, val texto: String)   // rol: "usuario" | "ia"
    private data class Respuesta(val ok: Boolean?, val respuesta: String?)

    suspend fun preguntar(pregunta: String, historial: List<Turno>): String = withContext(Dispatchers.IO) {
        if (BuildConfig.DEMO) return@withContext ApiDemo.responder(pregunta)
        check(url.isNotBlank()) { "Falta N8N_WEBHOOK_URL en local.properties" }
        val token = Credenciales.actuales()?.tokenChat ?: throw SinCredencialesException()
        val body = gson.toJson(mapOf("pregunta" to pregunta, "historial" to historial))
        val req = Request.Builder().url(url)
            .header("X-Webhook-Token", token)
            .post(body.toRequestBody(JSON))
            .build()
        Red.http.newCall(req).execute().use { resp ->
            if (resp.code == 401 || resp.code == 403) error("Tu sesión del asistente venció (entra de nuevo en Ajustes → Tu cuenta)")
            if (resp.code == 404) error("El asistente no está disponible")
            if (resp.code == 429) error("Hiciste muchas preguntas seguidas. Espera un rato y vuelve a intentar")
            if (!resp.isSuccessful) error("El asistente respondió ${resp.code}")
            val r = gson.fromJson(resp.body.string(), Respuesta::class.java)
            r?.respuesta?.takeIf { it.isNotBlank() } ?: error("Respuesta vacía")
        }
    }
}
