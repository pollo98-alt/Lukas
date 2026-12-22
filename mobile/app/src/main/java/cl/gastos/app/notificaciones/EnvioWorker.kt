package cl.gastos.app.notificaciones

import android.content.Context
import androidx.work.*
import cl.gastos.app.BuildConfig
import cl.gastos.app.comprobantes.CompartirActivity
import cl.gastos.app.data.Credenciales
import cl.gastos.app.data.Red
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Envía las capturas pendientes al webhook de n8n. WorkManager reintenta solo si no hay internet o falla. */
class EnvioWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    companion object {
        private const val NOMBRE = "envio-capturas"

        fun programar(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<EnvioWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(NOMBRE, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }

        /** n8n rechazó el token o pidió esperar: las demás capturas tendrían la misma respuesta. */
        private class DetenerEnvio(motivo: String) : Exception(motivo)

        private val gson = Gson()
        private val JSON = "application/json".toMediaType()
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (BuildConfig.N8N_WEBHOOK_URL.isBlank()) return@withContext Result.failure()
        Credenciales.iniciar(applicationContext)
        // Sin claves no se envía nada; las capturas quedan pendientes y se envían al guardar las claves
        val token = Credenciales.actuales()?.tokenNotificaciones ?: return@withContext Result.success()
        var huboError = false
        var huboGuardadas = false

        for (c in AlmacenCapturas.pendientes(applicationContext)) {
            // Los comprobantes de transferencia van a su propio webhook (mismo token)
            val esComprobante = c.paquete == CompartirActivity.PAQUETE
            val url = if (esComprobante) BuildConfig.N8N_WEBHOOK_URL.replace("gastos-notificacion", "gastos-comprobante")
                else BuildConfig.N8N_WEBHOOK_URL
            val body = gson.toJson(
                if (esComprobante) mapOf("id" to c.id, "texto" to c.texto, "recibida_en" to c.recibidaEn)
                else mapOf("id" to c.id, "paquete" to c.paquete, "titulo" to c.titulo,
                    "texto" to c.texto, "recibida_en" to c.recibidaEn)
            )
            val req = Request.Builder()
                .url(url)
                .header("X-Webhook-Token", token)
                .post(body.toRequestBody(JSON))
                .build()
            try {
                Red.http.newCall(req).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) throw DetenerEnvio("token rechazado por n8n (revisa Conexión)")
                    if (resp.code == 429) throw DetenerEnvio("n8n pidió esperar (límite de envíos)")
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val r = runCatching { JsonParser.parseString(resp.body.string()).asJsonObject }.getOrNull()
                    // Sin "guardada" no es una respuesta de n8n (p. ej. una página de error de un proxy):
                    // se reintenta en vez de darla por guardada
                    val guardada = r?.get("guardada")?.takeIf { it.isJsonPrimitive }?.asBoolean
                        ?: throw IllegalStateException("respuesta inesperada de n8n")
                    val detalle = r?.get("detalle")?.takeIf { !it.isJsonNull }?.asString
                    AlmacenCapturas.actualizar(applicationContext, c.id) {
                        it.copy(estado = if (guardada) "guardada" else "descartada", detalle = detalle)
                    }
                    if (guardada) {
                        huboGuardadas = true
                        // Monto y nombre completo del comercio para el aviso (si n8n los manda)
                        val mov = r?.get("movimiento")?.takeIf { it.isJsonObject }
                            ?.let { runCatching { gson.fromJson(it, Avisos.Movimiento::class.java) }.getOrNull() }
                        Avisos.movimientoRegistrado(applicationContext, c, detalle, mov)
                    }
                }
            } catch (e: Exception) {
                huboError = true
                AlmacenCapturas.actualizar(applicationContext, c.id) {
                    it.copy(intentos = it.intentos + 1, detalle = "Error: ${e.message}")
                }
                // Antes seguía con todas las demás y cada una recibía el mismo rechazo (y gastaba cupo del límite)
                if (e is DetenerEnvio) break
            }
        }
        // Si entró algún gasto nuevo, revisar si se llegó al 80% o al 100% de algún presupuesto
        if (huboGuardadas) runCatching { AlertasPresupuesto.revisar(applicationContext) }
        if (huboError) Result.retry() else Result.success()
    }
}
