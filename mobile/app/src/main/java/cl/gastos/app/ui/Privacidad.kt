package cl.gastos.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Qué hace Lukas con los datos. Lo exige la política de "Acceder con Google", y se ve antes de entrar y en Ajustes.
 * Tiene que ser verdad: si cambia qué se guarda, a dónde va o quién lo ve, se cambia también aquí.
 */
private val PUNTOS = listOf(
    "De tu cuenta de Google" to "Se guardan tu correo y el número que identifica tu cuenta, para saber quién eres. " +
        "Lukas no ve tu contraseña ni tus mensajes.",
    "De tu teléfono" to "Se leen los avisos de bancos y billeteras que hablan de dinero, y los comprobantes que tú compartes. " +
        "Se guardan el monto, el comercio, la fecha y el texto del aviso, y lo que escribes en la app, como tu saldo.",
    "Inteligencia artificial" to "Gemini, de Google, lee los avisos difíciles de entender y, si usas el asistente, " +
        "tu pregunta junto con un resumen de tus gastos.",
    "Quién los ve" to "En la app, solo tú. La persona que te invitó administra Lukas y tiene acceso a la base de datos. " +
        "No se venden ni se usan para publicidad.",
    "Cómo borrarlos" to "Cada movimiento se borra en Historial. Para borrar todo, también tu cuenta, pídeselo a quien te invitó.",
)

@Composable
fun BotonPrivacidad() {
    var abierto by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { abierto = true }) { Text("Tu privacidad") }
    if (abierto) AlertDialog(
        onDismissRequest = { abierto = false },
        title = { Text("Tu privacidad") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PUNTOS.forEach { (titulo, detalle) ->
                    Column {
                        Text(titulo, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(detalle, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { abierto = false }) { Text("Entendido") } },
    )
}
