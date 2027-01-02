package cl.gastos.app.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import cl.gastos.app.data.Credenciales
import cl.gastos.app.data.Sesion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Entrar a Lukas: "Continuar con Google" y, como respaldo, pegar las 3 claves a mano.
 * En los dos casos quedan cifradas con el Android Keystore (ver Credenciales) y nunca se muestran.
 * Al entrar o salir no avisa a nadie: la app se entera sola por Sesion.cambios y cierra esta pantalla.
 */
@Composable
fun PantallaConexion(puedeCancelar: Boolean, cancelar: () -> Unit) {
    val ctx = LocalContext.current
    val actividad = LocalActivity.current
    // De la actividad y no de esta pantalla: si Lukas se bloquea mientras eliges la cuenta, la entrada sigue su curso
    val alcance = LocalLifecycleOwner.current.lifecycleScope
    var conClaves by remember { mutableStateOf(!EntrarGoogle.disponible) }
    var entrando by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun entrar(accion: suspend () -> Unit) {
        if (entrando) return
        error = null; entrando = true
        alcance.launch {
            try {
                accion()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = Sesion.explicar(e)
                actividad?.let { EntrarGoogle.olvidar(it) }   // para poder elegir otra cuenta
            } finally {
                entrando = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (puedeCancelar) "Cambiar de cuenta" else "Te damos la bienvenida a Lukas",
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        if (!conClaves) {
            Text("Entra con tu cuenta de Google. Lukas solo recibe tu correo para saber quién eres: " +
                "no puede leer tus mensajes ni ver tu contraseña.", style = MaterialTheme.typography.bodyMedium)
            BotonEntrar("Continuar con Google", entrando, habilitado = actividad != null) {
                entrar { Sesion.entrarConGoogle(ctx, EntrarGoogle.pedirComprobante(actividad!!)) }
            }
        } else {
            PegarClaves(entrando) { entrar { Sesion.entrarConClaves(ctx, it) } }
        }
        if (entrando) Text("La primera vez puede tardar hasta un minuto.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (EntrarGoogle.disponible) TextButton(enabled = !entrando, onClick = { conClaves = !conClaves; error = null }) {
                Text(if (conClaves) "Usar Google" else "Tengo claves")
            }
            BotonPrivacidad()
            if (puedeCancelar) TextButton(enabled = !entrando, onClick = cancelar) { Text("Cancelar") }
        }
        if (puedeCancelar) {
            HorizontalDivider()
            TextButton(enabled = !entrando, onClick = {
                Sesion.cerrar(ctx)
                actividad?.let { alcance.launch { EntrarGoogle.olvidar(it) } }
            }) { Text("Cerrar sesión en este teléfono", color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun BotonEntrar(texto: String, entrando: Boolean, habilitado: Boolean = true, alTocar: () -> Unit) {
    Button(enabled = habilitado && !entrando, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), onClick = alTocar) {
        if (entrando) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
        }
        Text(if (entrando) "Entrando…" else texto)
    }
}

@Composable
private fun PegarClaves(entrando: Boolean, guardar: (Credenciales.Claves) -> Unit) {
    var apiKey by remember { mutableStateOf("") }
    var tokenNotif by remember { mutableStateOf("") }
    var tokenChat by remember { mutableStateOf("") }
    Text("Pega las claves de este teléfono. Quedan cifradas en el teléfono y no se respaldan. " +
        "Si se pierde o te roban el teléfono, avísale a quien te las dio para que las anule.", style = MaterialTheme.typography.bodyMedium)
    CampoSecreto("Clave del servidor", apiKey) { apiKey = it }
    CampoSecreto("Clave de notificaciones", tokenNotif) { tokenNotif = it }
    CampoSecreto("Clave del asistente", tokenChat) { tokenChat = it }
    BotonEntrar("Guardar", entrando) { guardar(Credenciales.Claves(apiKey, tokenNotif, tokenChat)) }
}

@Composable
private fun CampoSecreto(etiqueta: String, valor: String, cambiar: (String) -> Unit) {
    OutlinedTextField(
        value = valor,
        onValueChange = { cambiar(it.trim()) },
        label = { Text(etiqueta) },
        singleLine = true,
        // Oculto y sin sugerencias ni autocorrección: el teclado no aprende las claves
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
}
