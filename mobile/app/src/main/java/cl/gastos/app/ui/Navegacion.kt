package cl.gastos.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize

/**
 * Barra de pestañas flotante en forma de cápsula (idea tomada de la "Bottom Nav Bar" de 21st.dev, pasada a Compose).
 * La pestaña elegida se estira y muestra su nombre sobre una píldora de color; las demás muestran solo el ícono.
 */
@Composable
fun BarraNavegacion(titulos: List<String>, iconos: List<ImageVector>, elegida: Int, alElegir: (Int) -> Unit) {
    val vibrar = LocalHapticFeedback.current
    // Sin ancho para "ícono + nombre", las cinco se reparten el espacio (antes las últimas quedaban fuera de la pantalla)
    val angosta = faltaAncho()
    Surface(
        shape = RoundedCornerShape(32.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 10.dp,
    ) {
        Row(Modifier.padding(6.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(if (angosta) 0.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            titulos.forEachIndexed { i, titulo ->
                val tocar = {
                    if (i != elegida) vibrar.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    alElegir(i)
                }
                if (angosta) ItemCompacto(titulo, iconos[i], i == elegida, Modifier.weight(1f), tocar)
                else ItemNavegacion(titulo, iconos[i], i == elegida, tocar)
            }
        }
    }
}

/** Zona inferior: el lugar de las pestañas, sobre el fondo y fuera de la barra del sistema. */
@Composable
fun ZonaInferior(pestanas: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(horizontal = Espacio.l, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { pestanas() }
}

/** Pestaña para pantallas angostas o letra grande: el nombre va debajo del ícono y se achica si no cabe. */
@Composable
private fun ItemCompacto(titulo: String, icono: ImageVector, elegido: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val tinta = if (elegido) cs.primary else cs.onSurfaceVariant
    Column(
        modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(24.dp))
            .background(if (elegido) cs.primary.copy(alpha = 0.14f) else Color.Transparent)
            .selectable(selected = elegido, onClick = onClick, role = Role.Tab).padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icono, contentDescription = null, tint = tinta, modifier = Modifier.size(22.dp))
        Text(titulo, color = tinta, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false,
            fontWeight = if (elegido) FontWeight.Bold else FontWeight.Medium,
            autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = 11.sp, stepSize = 0.5.sp))
    }
}

@Composable
private fun ItemNavegacion(titulo: String, icono: ImageVector, elegido: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val fondo by animateColorAsState(if (elegido) cs.primary.copy(alpha = 0.14f) else Color.Transparent,
        spring(stiffness = Spring.StiffnessMediumLow), label = "fondo")
    val tinta by animateColorAsState(if (elegido) cs.primary else cs.onSurfaceVariant,
        spring(stiffness = Spring.StiffnessMediumLow), label = "tinta")
    // El ícono elegido da un pequeño salto (resorte)
    val escala by animateFloatAsState(if (elegido) 1.12f else 1f,
        spring(dampingRatio = 0.4f, stiffness = 500f), label = "escala")
    Row(
        Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(fondo)
            .selectable(selected = elegido, onClick = onClick, role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = androidx.compose.foundation.LocalIndication.current)
            .animateContentSize(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icono, contentDescription = if (elegido) null else titulo, tint = tinta,
            modifier = Modifier.size(24.dp).graphicsLayer { scaleX = escala; scaleY = escala })
        AnimatedVisibility(elegido,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) + expandHorizontally(expandFrom = Alignment.Start),
            exit = fadeOut(spring(stiffness = Spring.StiffnessHigh)) + shrinkHorizontally(shrinkTowards = Alignment.Start)) {
            Text(titulo, color = tinta, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        }
    }
}
