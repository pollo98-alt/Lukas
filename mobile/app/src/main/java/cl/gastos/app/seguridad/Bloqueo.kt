package cl.gastos.app.seguridad

import android.os.Build
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Bloqueo de la app con la huella, el rostro o el patrón/PIN del teléfono (MASVS-AUTH-2).
 * Se pide al abrir la app, y se vuelve a bloquear DE INMEDIATO al apagar la pantalla o cerrar la app.
 * Solo al cambiar a otra app (p. ej. al banco para compartir un comprobante) hay [ESPERA_MS] de margen.
 * Mientras está bloqueada no se muestra ningún dato (la interfaz ni siquiera se dibuja).
 */
object Bloqueo {
    /** Tiempo fuera de la app antes de volver a pedir el desbloqueo. */
    const val ESPERA_MS = 60_000L

    private val _bloqueada = MutableStateFlow(true)
    val bloqueada: StateFlow<Boolean> = _bloqueada

    @Volatile private var salioEn: Long? = null

    /** Pantalla apagada o app cerrada: se bloquea ya, sin margen. */
    fun bloquearYa() {
        _bloqueada.value = true
        salioEn = null
    }

    /** Llamar en onStop de la actividad. */
    fun alSalir() {
        if (!_bloqueada.value) salioEn = SystemClock.elapsedRealtime()
    }

    /** Llamar en onStart: vuelve a bloquear si estuvo fuera más del tiempo de espera. */
    fun alVolver() {
        val salio = salioEn ?: return
        if (SystemClock.elapsedRealtime() - salio > ESPERA_MS) _bloqueada.value = true
        salioEn = null
    }

    /** Huella/rostro o, si no hay o falla, el patrón/PIN/contraseña del teléfono. */
    private fun autenticadores(): Int =
        // En Android 9 y 10 no se puede combinar biometría "fuerte" con el patrón: se usa la "débil"
        if (Build.VERSION.SDK_INT >= 30) BIOMETRIC_STRONG or DEVICE_CREDENTIAL else BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    /** ¿El teléfono tiene algún bloqueo configurado (patrón, PIN, huella…)? */
    fun disponible(actividad: FragmentActivity): Boolean =
        BiometricManager.from(actividad).canAuthenticate(autenticadores()) == BiometricManager.BIOMETRIC_SUCCESS

    /**
     * Muestra el diálogo del sistema. Si el teléfono no tiene ningún bloqueo configurado, no hay con qué
     * verificar: se deja pasar (la pantalla de bloqueo lo advierte) para no dejar al usuario fuera de su app.
     */
    fun pedir(actividad: FragmentActivity, alFallar: (String) -> Unit = {}) {
        if (!_bloqueada.value) return
        if (!disponible(actividad)) { _bloqueada.value = false; return }
        val prompt = BiometricPrompt(actividad, ContextCompat.getMainExecutor(actividad),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) {
                    _bloqueada.value = false
                }
                override fun onAuthenticationError(codigo: Int, mensaje: CharSequence) {
                    alFallar(mensaje.toString())
                }
            })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Desbloquear Lukas")
                .setSubtitle("Usa tu huella o el bloqueo de tu teléfono")
                .setAllowedAuthenticators(autenticadores())
                .build()
        )
    }
}
