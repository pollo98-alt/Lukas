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

/**
 * Barra de pestañas flotante en forma de cápsula (idea tomada de la "Bottom Nav Bar" de 21st.dev, pasada a Compose).
 * La pestaña elegida se estira y muestra su nombre sobre una píldora de color; las demás muestran solo el ícono.
 */
@Composable
fun BarraNavegacion(titulos: List<String>, iconos: List<ImageVector>, elegida: Int, alElegir: (Int) -> Unit) {
    val vibrar = LocalHapticFeedback.current
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            shadowElevation = 10.dp,
        ) {
            Row(Modifier.padding(6.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                titulos.forEachIndexed { i, titulo ->
                    ItemNavegacion(titulo, iconos[i], i == elegida) {
                        if (i != elegida) vibrar.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        alElegir(i)
                    }
                }
            }
        }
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
        Icon(icono, contentDescription = titulo, tint = tinta,
            modifier = Modifier.size(24.dp).graphicsLayer { scaleX = escala; scaleY = escala })
        AnimatedVisibility(elegido,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) + expandHorizontally(expandFrom = Alignment.Start),
            exit = fadeOut(spring(stiffness = Spring.StiffnessHigh)) + shrinkHorizontally(shrinkTowards = Alignment.Start)) {
            Text(titulo, color = tinta, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        }
    }
}
