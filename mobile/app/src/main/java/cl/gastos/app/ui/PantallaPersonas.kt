package cl.gastos.app.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import cl.gastos.app.BuildConfig
import cl.gastos.app.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Ajustes → "Tu cuenta": con qué cuenta entras, vincular Google y (solo el dueño) Personas. */
@Composable
fun TarjetaCuenta(abrirConexion: () -> Unit, abrirPersonas: () -> Unit) {
    val actividad = LocalActivity.current
    val alcance = LocalLifecycleOwner.current.lifecycleScope   // sigue aunque Lukas se bloquee mientras eliges la cuenta
    var yo by remember { mutableStateOf<Persona?>(null) }
    var mensaje by remember { mutableStateOf<String?>(null) }
    var vinculando by remember { mutableStateOf(false) }
    suspend fun cargar() { yo = runCatching { Sesion.yo() }.getOrNull() }
    LaunchedEffect(Unit) { if (!BuildConfig.DEMO) cargar() }

    Tarjeta {
        Text("Tu cuenta", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(yo?.let { p -> p.nombreVisible + if (p.vinculada && p.correo != null) " · ${p.correo}" else " · entras con claves" }
            ?: "La cuenta que usa este teléfono.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        if (yo?.vinculada == false && EntrarGoogle.disponible && actividad != null) {
            Button(enabled = !vinculando, onClick = {
                vinculando = true; mensaje = null
                alcance.launch {
                    try {
                        val comprobante = EntrarGoogle.pedirComprobante(actividad)
                        ApiClient.personas.vincular(EntradaGoogle(comprobante)).exigirExito()
                        mensaje = "Listo: en tu próximo teléfono entra con esa cuenta"
                        cargar()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        mensaje = Sesion.explicar(e)
                        EntrarGoogle.olvidar(actividad)
                    } finally {
                        vinculando = false
                    }
                }
            }) { Text(if (vinculando) "Vinculando…" else "Vincular mi Google") }
        }
        if (yo?.dueno == true) OutlinedButton(onClick = abrirPersonas) { Text("Personas") }
        OutlinedButton(onClick = abrirConexion) { Text("Cambiar de cuenta o cerrar sesión") }
        mensaje?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Solo el dueño: autorizar a alguien por su Gmail o quitarle el acceso. El servidor también lo comprueba. */
@Composable
fun PantallaPersonas(volver: () -> Unit) {
    val alcance = rememberCoroutineScope()
    var personas by remember { mutableStateOf<List<Persona>?>(null) }
    var mensaje by remember { mutableStateOf<String?>(null) }
    var ocupado by remember { mutableStateOf(false) }
    var nombre by remember { mutableStateOf("") }
    var correo by remember { mutableStateOf("") }
    var editando by remember { mutableStateOf<Persona?>(null) }
    var quitando by remember { mutableStateOf<Persona?>(null) }

    fun hacer(listo: String?, accion: suspend () -> Unit) {
        if (ocupado) return
        ocupado = true; mensaje = null
        alcance.launch {
            try {
                accion()
                personas = ApiClient.personas.listar()
                mensaje = listo
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mensaje = Sesion.explicar(e)
            } finally {
                ocupado = false
            }
        }
    }
    LaunchedEffect(Unit) { hacer(null) {} }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = volver) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
            Text("Personas", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Text("Cada persona ve solo sus propios gastos.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (ocupado) LinearProgressIndicator(Modifier.fillMaxWidth())
        mensaje?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }

        Tarjeta {
            Text("Agregar a alguien", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            OutlinedTextField(nombre, { nombre = it.take(30) }, label = { Text("Nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            CampoGmail(correo) { correo = it }
            Spacer(Modifier.height(8.dp))
            Button(enabled = !ocupado && nombre.isNotBlank() && correo.isNotBlank(), onClick = {
                hacer("Listo. Pásale la app y que toque \"Continuar con Google\"") {
                    ApiClient.personas.agregar(NuevaPersona(nombre, correo))
                    nombre = ""; correo = ""
                }
            }) { Text("Autorizar") }
        }

        personas?.forEach { p ->
            Tarjeta {
                Text(p.nombreVisible, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                p.correo?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Text(p.situacion, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!p.dueno) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !ocupado, onClick = { editando = p }) { Text(if (p.correo == null) "Agregar Gmail" else "Cambiar Gmail") }
                    if (p.conAcceso || p.correo != null) TextButton(enabled = !ocupado, onClick = { quitando = p }) {
                        Text("Quitar acceso", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    editando?.let { p ->
        var nuevo by remember(p.id) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { editando = null }, title = { Text("Gmail de ${p.nombreVisible}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (p.vinculada) Text("Se cerrará su sesión y tendrá que entrar con el Gmail nuevo.")
                    CampoGmail(nuevo) { nuevo = it }
                }
            },
            confirmButton = { TextButton(enabled = nuevo.isNotBlank(), onClick = {
                editando = null
                hacer("Gmail guardado") { ApiClient.personas.cambiarCorreo(p.id, CambioCorreo(nuevo)).exigirExito() }
            }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { editando = null }) { Text("Cancelar") } })
    }
    quitando?.let { p ->
        AlertDialog(onDismissRequest = { quitando = null }, title = { Text("¿Quitar el acceso a ${p.nombreVisible}?") },
            text = { Text("Su app dejará de funcionar de inmediato. Sus movimientos no se borran y puedes volver a autorizar a esta persona.") },
            confirmButton = { TextButton(onClick = {
                quitando = null
                hacer("Acceso quitado") { ApiClient.personas.quitarAcceso(p.id).exigirExito() }
            }) { Text("Quitar acceso", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { quitando = null }) { Text("Cancelar") } })
    }
}

@Composable
private fun CampoGmail(valor: String, cambiar: (String) -> Unit) {
    OutlinedTextField(valor, { cambiar(it.trim().take(80)) }, label = { Text("Gmail") }, placeholder = { Text("nombre@gmail.com") },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth())
}
