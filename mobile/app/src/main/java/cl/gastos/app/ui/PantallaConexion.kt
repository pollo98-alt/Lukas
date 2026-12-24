package cl.gastos.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cl.gastos.app.data.Credenciales
import cl.gastos.app.notificaciones.EnvioWorker

/**
 * Pantalla "Conexión": aquí se escriben la API key de Render y los tokens de n8n de este teléfono.
 * Se guardan cifrados con el Android Keystore (ver Credenciales). Por seguridad los campos nunca muestran
 * las claves guardadas: para cambiar una hay que escribir las tres de nuevo.
 */
@Composable
fun PantallaConexion(puedeCancelar: Boolean, alTerminar: () -> Unit) {
    val ctx = LocalContext.current
    var apiKey by remember { mutableStateOf("") }
    var tokenNotif by remember { mutableStateOf("") }
    var tokenChat by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Conexión", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Pega las claves de este teléfono. Quedan cifradas en el teléfono y no se respaldan. " +
                "Si se pierde o te roban el teléfono, avísale a quien te las dio para que las anule.",
            style = MaterialTheme.typography.bodyMedium,
        )
        CampoSecreto("Clave del servidor", apiKey) { apiKey = it }
        CampoSecreto("Clave de notificaciones", tokenNotif) { tokenNotif = it }
        CampoSecreto("Clave del asistente", tokenChat) { tokenChat = it }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                error = Credenciales.guardar(ctx, apiKey, tokenNotif, tokenChat)
                if (error == null) {
                    EnvioWorker.programar(ctx)   // envía lo que haya quedado pendiente
                    alTerminar()
                }
            }) { Text("Guardar") }
            if (puedeCancelar) TextButton(onClick = alTerminar) { Text("Cancelar") }
        }
        if (puedeCancelar) {
            HorizontalDivider()
            TextButton(onClick = { Credenciales.borrar(ctx); alTerminar() }) {
                Text("Borrar las claves de este teléfono", color = MaterialTheme.colorScheme.error)
            }
        }
    }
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
