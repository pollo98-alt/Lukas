package cl.gastos.app

import android.app.Application
import android.util.Log
import java.io.File
import java.time.LocalDateTime

/**
 * Guarda el error si la app se cierra inesperadamente, para mostrarlo la próxima vez que se abra
 * (pantalla Capturas → "La app se cerró la última vez").
 */
class GastosApp : Application() {

    override fun onCreate() {
        super.onCreate()
        cl.gastos.app.data.Credenciales.iniciar(this)
        cl.gastos.app.data.Preferencias.iniciar(this)
        cl.gastos.app.data.Sesion.iniciar(this)
        cl.gastos.app.ui.montosOcultos = cl.gastos.app.data.Preferencias.montosOcultos.value
        if (!BuildConfig.DEMO) cl.gastos.app.notificaciones.NotificacionListener.asegurarConexion(this)
        cl.gastos.app.data.Chats.iniciar(this)
        cl.gastos.app.data.Metas.iniciar(this)
        cl.gastos.app.widget.WidgetSaldo.iniciar(this)
        // En segundo plano: lee la cola de avisos y, si la dejó sin cifrar una versión anterior, la cifra
        kotlin.concurrent.thread { runCatching { cl.gastos.app.notificaciones.AlmacenCapturas.iniciar(this) } }
        // Widget, alertas, resumen del día 1 y recordatorios de cobros (cada ~6 horas, también con la app cerrada)
        cl.gastos.app.notificaciones.TareasDiarias.programar(this)
        // Al apagar la pantalla la app queda bloqueada al instante (pide huella/patrón al volver).
        // SCREEN_OFF solo se puede escuchar registrándolo en código, no en el manifiesto.
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context, i: android.content.Intent) =
                    cl.gastos.app.seguridad.Bloqueo.bloquearYa()
            },
            android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { hilo, error ->
            runCatching {
                archivoError(this).writeText(
                    "Fecha: ${LocalDateTime.now()}\nVersión: ${BuildConfig.VERSION_NAME}\n" +
                        "Hilo: ${hilo.name}\n\n${Log.getStackTraceString(error)}"
                )
            }
            anterior?.uncaughtException(hilo, error)
        }
    }

    companion object {
        fun archivoError(app: android.content.Context) = File(app.filesDir, "ultimo_error.txt")
    }
}
