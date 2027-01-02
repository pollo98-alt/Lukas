package cl.gastos.app.ui

import android.app.Activity
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import cl.gastos.app.BuildConfig
import cl.gastos.app.data.Sesion
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/** Abre el selector de cuentas de Google del teléfono. Lukas nunca ve la contraseña: solo recibe un comprobante. */
object EntrarGoogle {
    val disponible: Boolean get() = BuildConfig.GOOGLE_CLIENT_ID.isNotBlank()

    /** El comprobante (ID token) de la cuenta elegida. Si no se obtiene, [Sesion.Falla] dice qué hacer. */
    suspend fun pedirComprobante(actividad: Activity): String {
        val pedido = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_CLIENT_ID).build())
            .build()
        val credencial = try {
            CredentialManager.create(actividad).getCredential(actividad, pedido).credential
        } catch (e: GetCredentialCancellationException) {
            // Google usa este mismo error si cierras el selector o si la app está mal registrada en Google Cloud:
            // por eso nunca se queda callado, y el código (si viene) dice cuál de los dos fue
            throw Sesion.Falla("No se completó la entrada con Google. Toca el botón y elige tu cuenta${codigo(e.message)}")
        } catch (e: NoCredentialException) {
            throw Sesion.Falla("Agrega tu cuenta de Google en los ajustes del teléfono y vuelve a intentar")
        } catch (e: GetCredentialException) {
            throw Sesion.Falla("Google no pudo abrir tus cuentas. Revisa internet y que Google Play esté actualizado${codigo(e.message)}")
        }
        if (credencial !is CustomCredential || credencial.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
            throw Sesion.Falla("Google entregó una respuesta que Lukas no reconoce")
        return GoogleIdTokenCredential.createFrom(credencial.data).idToken
    }

    /** "[16] Account reauth failed." → " (código 16)" */
    internal fun codigo(mensaje: String?): String =
        Regex("""\[(\d+)]""").find(mensaje.orEmpty())?.let { " (código ${it.groupValues[1]})" }.orEmpty()

    /** Para poder elegir otra cuenta la próxima vez. */
    suspend fun olvidar(actividad: Activity) {
        runCatching { CredentialManager.create(actividad).clearCredentialState(ClearCredentialStateRequest()) }
    }
}
