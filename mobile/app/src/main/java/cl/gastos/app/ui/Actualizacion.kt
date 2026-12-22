package cl.gastos.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cl.gastos.app.data.Actualizador
import cl.gastos.app.data.VersionApp
import kotlinx.coroutines.launch
import java.io.File

/**
 * Al abrir la app revisa si hay una versión nueva. Si la hay, ofrece actualizar: descarga el APK, y la primera vez pide
 * el permiso de Android "Instalar apps desconocidas"; luego abre el instalador (el usuario toca "Instalar").
 */
@Composable
fun AvisoActualizacion() {
    val ctx = LocalContext.current
    val alcance = rememberCoroutineScope()
    var version by remember { mutableStateOf<VersionApp?>(null) }
    var descartada by rememberSaveable { mutableStateOf(false) }   // "Después": no insiste hasta la próxima vez
    var progreso by remember { mutableStateOf<Float?>(null) }
    var apk by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { version = Actualizador.buscar() }
    val v = version ?: return
    if (descartada) return

    fun instalar(archivo: File) {
        if (Actualizador.puedeInstalar(ctx)) Actualizador.instalar(ctx, archivo) else Actualizador.pedirPermiso(ctx)
    }

    val descargando = progreso != null && apk == null && error == null
    AlertDialog(
        onDismissRequest = { if (!descargando) descartada = true },
        title = { Text("Hay una versión nueva: ${v.versionName}") },
        text = {
            Column {
                when {
                    error != null -> Text("No se pudo actualizar: $error. Puedes intentarlo de nuevo.")
                    apk != null && !Actualizador.puedeInstalar(ctx) ->
                        Text("Falta un permiso: en la pantalla que se abre, activa \"Permitir desde esta fuente\" para Lukas, " +
                            "vuelve aquí y toca Instalar.")
                    apk != null -> Text("Lista. Toca Instalar y confirma en la pantalla de Android. Tus datos se mantienen.")
                    descargando -> {
                        Text("Descargando…")
                        Spacer(Modifier.height(12.dp))
                        val p = progreso ?: 0f
                        if (p >= 0f) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    else -> Text(v.notas?.takeIf { it.isNotBlank() } ?: "Trae mejoras y arreglos.")
                }
            }
        },
        confirmButton = {
            when {
                apk != null -> TextButton(onClick = { instalar(apk!!) }) { Text("Instalar") }
                !descargando -> TextButton(onClick = {
                    error = null
                    progreso = 0f
                    alcance.launch {
                        try {
                            val archivo = Actualizador.descargar(ctx, v) { progreso = it }
                            apk = archivo
                            instalar(archivo)
                        } catch (e: Exception) {
                            error = e.message ?: "error de conexión"
                        }
                    }
                }) { Text(if (error != null) "Reintentar" else "Actualizar") }
            }
        },
        dismissButton = {
            if (!descargando) TextButton(onClick = { descartada = true }) { Text("Después") }
        },
    )
}
