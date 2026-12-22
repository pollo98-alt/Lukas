package cl.gastos.app.data

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Un solo cliente HTTP para toda la app (comparte conexiones y hilos). */
object Red {
    /**
     * Esperas largas a propósito: Render tarda hasta un minuto si el servicio estaba dormido, y n8n + Gemini
     * tardan 5-15 s. OkHttp espera por defecto solo 10 s la respuesta (readTimeout), aunque callTimeout sea mayor.
     */
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .build()
}

/**
 * Falta escribir las claves en la pantalla "Conexión". Es una IOException para que OkHttp y Retrofit la
 * entreguen como un error de red normal (una RuntimeException en un interceptor cerraría la app).
 */
class SinCredencialesException : java.io.IOException("Faltan las claves de conexión")
