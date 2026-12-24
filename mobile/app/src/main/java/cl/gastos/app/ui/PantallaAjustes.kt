package cl.gastos.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.gastos.app.BuildConfig
import cl.gastos.app.data.Preferencias
import cl.gastos.app.notificaciones.NotificacionListener

/** Ajustes: lo técnico o poco frecuente, para que el resto de la app se vea simple y automática. */
@Composable
fun PantallaAjustes(volver: () -> Unit, abrirConexion: () -> Unit) {
    val ctx = LocalContext.current
    val corregir by Preferencias.corregirMontos.collectAsStateWithLifecycle()
    val alertas by Preferencias.alertasPresupuesto.collectAsStateWithLifecycle()
    val resumen by Preferencias.resumenMensual.collectAsStateWithLifecycle()
    val cobros by Preferencias.recordatoriosCobros.collectAsStateWithLifecycle()
    var paquetes by remember { mutableStateOf<List<String>?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = volver) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
            Text("Ajustes", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        Tarjeta {
            Opcion("Alertas de presupuesto", "Te avisa al llegar al 80% y al 100% del presupuesto de una categoría.",
                alertas) { Preferencias.cambiarAlertasPresupuesto(ctx, it) }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Opcion("Resumen del mes", "El día 1 te llega una notificación con cuánto gastaste el mes anterior.",
                resumen) { Preferencias.cambiarResumenMensual(ctx, it) }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Opcion("Aviso de cobros fijos", "Te avisa 2 días antes de un cobro que se repite cada mes (Netflix, gimnasio, cuentas).",
                cobros) { Preferencias.cambiarRecordatoriosCobros(ctx, it) }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Opcion("Corregir montos", "Al tocar un movimiento en Historial podrás cambiar su monto si el banco lo informó mal. " +
                "Se guarda también el monto original.", corregir) { Preferencias.cambiarCorregirMontos(ctx, it) }
        }

        Tarjeta {
            Text("Conexión", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("Claves de este teléfono para el servidor y el asistente.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = abrirConexion) { Text("Cambiar claves de conexión") }
        }

        Tarjeta {
            Text("Notificaciones que se escuchan", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("Si una compra no se registra, revisa aquí si la app del banco aparece con ✔ mientras su aviso esté visible.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text("Lukas escucha a: " + NotificacionListener.BANCOS.values.sorted().joinToString(", ") + ".",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { paquetes = NotificacionListener.activo?.paquetesActivos() ?: emptyList() }) {
                Text("¿Qué apps tienen notificaciones ahora?")
            }
            paquetes?.let { lista ->
                Text(
                    if (lista.isEmpty()) "Ninguna (o falta el permiso de acceso a notificaciones)."
                    else lista.joinToString("\n") { p -> (if (NotificacionListener.esPaqueteBanco(p)) "✔ " else "• ") + NotificacionListener.nombreApp(p) },
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp),
                )
            }
        }

        Text("Lukas ${BuildConfig.VERSION_NAME} · se actualiza sola al abrirla", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun Opcion(titulo: String, detalle: String, activo: Boolean, cambiar: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titulo, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(detalle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = activo, onCheckedChange = cambiar)
    }
}
