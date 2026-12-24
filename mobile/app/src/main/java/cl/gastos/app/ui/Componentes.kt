package cl.gastos.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Piezas que se repiten en varias pantallas. Los emojis son adorno: el lector de pantalla no los lee.

/** Pantalla sin datos o con error. Se puede deslizar: en horizontal o con letra grande no cabe entera. */
@Composable
fun EstadoVacio(emoji: String, titulo: String, detalle: String, accion: String? = null, onAccion: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(emoji, fontSize = 48.sp, modifier = Modifier.clearAndSetSemantics { })
        Spacer(Modifier.height(Espacio.m))
        Text(titulo, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(Espacio.xs))
        Text(detalle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center)
        if (accion != null) {
            Spacer(Modifier.height(Espacio.l))
            FilledTonalButton(onClick = onAccion) { Text(accion) }
        }
    }
}

@Composable
fun Seccion(titulo: String, modifier: Modifier = Modifier, accion: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = Espacio.s).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(titulo, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
        accion?.invoke()
    }
}

@Composable
fun Tarjeta(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth().profundidad(),
        shape = Forma.tarjeta,
        colors = coloresTarjeta(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) { Column(Modifier.padding(Espacio.l), content = content) }
}

/** Sombra violeta, degradado suave y borde fino: las tarjetas se despegan del fondo (sobre todo en modo oscuro). */
@Composable
fun Modifier.profundidad(): Modifier {
    val degradado = if (isSystemInDarkTheme()) Marca.tarjetaOscura else Marca.tarjetaClara
    return shadow(8.dp, Forma.tarjeta, ambientColor = Marca.sombra, spotColor = Marca.sombra)
        .background(Brush.linearGradient(degradado), Forma.tarjeta)
        .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), Forma.tarjeta)
}

/** Para las Card con profundidad: transparentes, para que se vea el degradado. */
@Composable
fun coloresTarjeta() = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface)

/** Avisos sobre el contenido (permiso, errores, pendientes): todos con la misma forma. */
@Composable
fun TarjetaAviso(titulo: String, detalle: String, fondo: Color, tinta: Color, onClick: (() -> Unit)? = null,
                 contenido: (@Composable ColumnScope.() -> Unit)? = null) {
    val forma = Modifier.fillMaxWidth().padding(horizontal = Espacio.l, vertical = 6.dp)
    val colores = CardDefaults.cardColors(containerColor = fondo, contentColor = tinta)
    val cuerpo: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.padding(Espacio.l)) {
            Text(titulo, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(detalle, style = MaterialTheme.typography.bodyMedium)
            contenido?.invoke(this)
        }
    }
    if (onClick == null) Card(modifier = forma, shape = Forma.tarjeta, colors = colores, content = cuerpo)
    else Card(onClick = onClick, modifier = forma, shape = Forma.tarjeta, colors = colores, content = cuerpo)
}

@Composable
fun BurbujaEmoji(emoji: String, color: Color, tamano: Int = 40, intensidad: Float = 0.38f) {
    Box(
        Modifier.size(tamano.dp).clip(CircleShape).background(color.copy(alpha = intensidad)).clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) { Text(emoji, fontSize = (tamano * 0.45).sp) }
}

/** Barra de avance (presupuestos, saldo y metas). El valor siempre va también escrito al lado. */
@Composable
fun BarraAvance(fraccion: Float, color: Color, alto: Dp = 8.dp) {
    Box(Modifier.fillMaxWidth().height(alto).clip(Forma.pastilla).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(fraccion.coerceIn(0.001f, 1f)).fillMaxHeight().clip(Forma.pastilla).background(color))
    }
}

/** Botón "Agregar" (efectivo y lo que el banco no avisa). Vive en Historial, junto a la lista. */
@Composable
fun BotonAgregar(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(onClick = onClick, shape = Forma.campo, modifier = modifier.heightIn(min = 48.dp)) {
        Icon(Icons.Filled.Add, null, Modifier.size(20.dp))
        Spacer(Modifier.width(Espacio.s))
        Text("Agregar", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}
