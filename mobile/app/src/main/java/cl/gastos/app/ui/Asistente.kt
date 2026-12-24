package cl.gastos.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.delay

private val SUGERENCIAS = listOf(
    "¿En qué gasté más este mes?",
    "¿Qué gastos podría recortar?",
    "¿Cuánto recibí por transferencias?",
    "¿Estoy gastando más que el mes pasado?",
    "¿Cuánto gasto en delivery?",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PantallaAsistente(
    estado: EstadoUi,
    preguntar: (String) -> Unit,
    reintentar: () -> Unit,
    limpiar: () -> Unit,
    cambiarChat: (Int) -> Unit,
    respuestaEscrita: () -> Unit,
) {
    var texto by rememberSaveable { mutableStateOf("") }
    val lista = rememberLazyListState()
    val enviar = { if (texto.isNotBlank() && !estado.pensando) { preguntar(texto); texto = "" } }

    // Al abrir el teclado la lista se achica: se baja al último mensaje para seguir leyéndolo
    val tecladoVisible = WindowInsets.isImeVisible
    LaunchedEffect(estado.chat.size, estado.pensando, tecladoVisible, estado.chatActivo) {
        val total = estado.chat.size + if (estado.pensando) 1 else 0
        if (total > 0) lista.animateScrollToItem(total - 1)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        SelectorChats(estado, cambiarChat, limpiar)

        if (estado.chat.isEmpty()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val flota = androidx.compose.animation.core.rememberInfiniteTransition(label = "flota")
                val dy by flota.animateFloat(0f, -10f, androidx.compose.animation.core.infiniteRepeatable(
                    androidx.compose.animation.core.tween(1400, easing = Suave), androidx.compose.animation.core.RepeatMode.Reverse), label = "dy")
                Text("✨", fontSize = 44.sp, modifier = Modifier.graphicsLayer { translationY = dy }.clearAndSetSemantics { })
                Spacer(Modifier.height(8.dp))
                Text("Pregúntale a Gemini sobre tus gastos", style = MaterialTheme.typography.titleMedium)
                Text("Usa tus movimientos de los últimos 90 días.", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(20.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SUGERENCIAS.forEachIndexed { i, s ->
                        SuggestionChip(onClick = { preguntar(s) }, label = { Text(s) }, modifier = Modifier.entradaEscalonada(i + 1, 80))
                    }
                }
            }
        } else {
            LazyColumn(
                state = lista, modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(estado.chat, key = { i, _ -> "c${estado.chatActivo}m$i" }) { i, m ->
                    Box(Modifier.animateItem().entradaEscalonada(0, 0)) {
                        Burbuja(m, escribir = i == estado.ultimaRespuestaNueva, alTerminar = respuestaEscrita,
                            reintentar = if (m.error && i == estado.chat.lastIndex && !estado.pensando) reintentar else null)
                    }
                }
                if (estado.pensando) item(key = "pensando") {
                    Box(Modifier.animateItem().entradaEscalonada(0, 0)) { Burbuja(Mensaje("ia", ""), pensando = true) }
                }
            }
        }

        Text("Gemini puede equivocarse. Revisa los montos en Historial.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp))
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = texto, onValueChange = { if (it.length <= 500) texto = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Escribe tu pregunta…") },
                shape = Forma.campo, maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { enviar() }),
            )
            Spacer(Modifier.width(8.dp))
            FilledIconButton(onClick = enviar, enabled = texto.isNotBlank() && !estado.pensando,
                modifier = Modifier.size(52.dp)) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar pregunta")
            }
        }
    }
}

/**
 * Las 2 conversaciones guardadas en el teléfono. Cada una se llama como su primera pregunta.
 * Mientras la IA piensa no se puede cambiar (la respuesta debe llegar al chat donde preguntaste).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectorChats(estado: EstadoUi, cambiarChat: (Int) -> Unit, limpiar: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            estado.titulosChats.forEachIndexed { i, titulo ->
                SegmentedButton(
                    selected = i == estado.chatActivo,
                    onClick = { cambiarChat(i) },
                    enabled = !estado.pensando || i == estado.chatActivo,
                    shape = SegmentedButtonDefaults.itemShape(i, estado.titulosChats.size),
                    label = {
                        Text(titulo ?: "Chat ${i + 1} · nuevo", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium)
                    },
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Tus 2 chats se guardan solo en este teléfono.", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (estado.chat.isNotEmpty()) {
                TextButton(onClick = limpiar, enabled = !estado.pensando) {
                    Icon(Icons.Filled.Delete, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Vaciar este chat")
                }
            }
        }
    }
}

@Composable
private fun Burbuja(m: Mensaje, pensando: Boolean = false, escribir: Boolean = false, alTerminar: () -> Unit = {},
                    reintentar: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    val esUsuario = m.rol == "usuario"
    val (fondo, tinta) = when {
        esUsuario -> cs.primary to cs.onPrimary
        m.error -> cs.errorContainer to cs.onErrorContainer
        else -> cs.surface to cs.onSurface
    }
    // Gemini a veces responde con **negritas** de Markdown: se quitan los asteriscos
    val completo = remember(m.texto) { m.texto.replace("**", "").replace(Regex("(?m)^\\s*[*-] "), "• ") }
    // La respuesta nueva se "escribe" rápido (como si la IA tecleara); las guardadas aparecen completas
    var visibles by remember(completo, escribir) { mutableIntStateOf(if (escribir) 0 else completo.length) }
    LaunchedEffect(completo, escribir) {
        if (!escribir) return@LaunchedEffect
        val paso = (completo.length / 70).coerceAtLeast(1)   // ~1,2 s sin importar el largo
        while (visibles < completo.length) {
            delay(16)
            visibles = (visibles + paso).coerceAtMost(completo.length)
        }
        alTerminar()
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (esUsuario) Arrangement.End else Arrangement.Start) {
        if (!esUsuario) { Text(if (m.error) "⚠️" else "✨", fontSize = 18.sp, modifier = Modifier.padding(top = 6.dp, end = 6.dp).clearAndSetSemantics { }) }
        Box(
            Modifier.weight(1f, fill = false).widthIn(max = 480.dp)   // en tablets la línea no se hace eterna
                .padding(start = if (esUsuario) 40.dp else 0.dp, end = if (esUsuario) 0.dp else 16.dp)
                .semantics { if (!esUsuario) liveRegion = LiveRegionMode.Polite }
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp,
                    bottomStart = if (esUsuario) 20.dp else 6.dp, bottomEnd = if (esUsuario) 6.dp else 20.dp))
                .background(fondo).padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            if (pensando) {
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Revisando tus movimientos", color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(10.dp))
                    PuntosEscribiendo(tinta.copy(alpha = 0.7f))
                }
            } else {
                // El texto completo invisible reserva el tamaño final: la burbuja no "salta" mientras se escribe
                Column {
                Box {
                    if (visibles < completo.length) Text(completo, color = androidx.compose.ui.graphics.Color.Transparent,
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.clearAndSetSemantics { })
                    // Se puede mantener presionado para copiar un monto o la respuesta
                    SelectionContainer { Text(completo.take(visibles), color = tinta, style = MaterialTheme.typography.bodyMedium) }
                }
                if (reintentar != null) TextButton(onClick = reintentar, contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = tinta)) { Text("Reintentar", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
