package cl.gastos.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.gastos.app.seguridad.Bloqueo
import cl.gastos.app.ui.AppGastos
import cl.gastos.app.ui.PantallaBloqueo

// FragmentActivity (y no ComponentActivity) porque el diálogo de huella/patrón del sistema lo necesita
class MainActivity : FragmentActivity() {

    private val pedirAvisos = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()           // pantalla de inicio azul con la billetera
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Android 13+: no mostrar el contenido de la app en la lista de apps recientes (datos financieros)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        // Android 13+: permiso para mostrar "Movimiento registrado" cuando se guarda una compra
        if (Build.VERSION.SDK_INT >= 33 && !BuildConfig.DEMO) pedirAvisos.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent {
            val bloqueada by Bloqueo.bloqueada.collectAsStateWithLifecycle()
            // Bloqueada: solo la pantalla de bloqueo; los datos ni se cargan en la interfaz
            // La versión demo solo tiene datos inventados: no pide huella
            if (bloqueada && !BuildConfig.DEMO) PantallaBloqueo(sinBloqueo = !Bloqueo.disponible(this)) { Bloqueo.pedir(this) }
            else AppGastos()
        }
    }

    override fun onStart() {
        super.onStart()
        Bloqueo.alVolver()
        Bloqueo.pedir(this)
    }

    override fun onStop() {
        super.onStop()
        // Cerrar la app (atrás) bloquea de inmediato; cambiar a otra app deja 1 minuto de margen
        if (isFinishing) Bloqueo.bloquearYa() else Bloqueo.alSalir()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Deslizada en Recientes u otro cierre que no sea un giro de pantalla: bloquear
        if (!isChangingConfigurations) Bloqueo.bloquearYa()
    }
}
