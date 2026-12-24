package cl.gastos.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.gastos.app.notificaciones.Avisos
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val DURACION_MS = 4000

/**
 * Aviso animado dentro de la app cuando se registra un movimiento (la notificación del sistema no se puede
 * animar: la dibuja Android). Baja desde arriba, dibuja un ✓ con una onda y se va solo; tocarlo lo cierra.
 * `alLlegar` se usa para actualizar los datos y que el movimiento nuevo aparezca de inmediato.
 */
@Composable
fun AvisoRegistroAnimado(alLlegar: () -> Unit, modifier: Modifier = Modifier) {
    var actual by remember { mutableStateOf<Avisos.Registro?>(null) }
    var ultimo by remember { mutableStateOf<Avisos.Registro?>(null) }   // se sigue mostrando mientras sale
    var llegada by remember { mutableIntStateOf(0) }                    // reinicia las animaciones con cada aviso
    LaunchedEffect(Unit) {
        Avisos.registros.collect { r ->
            ultimo = r; actual = r; llegada++
            alLlegar()
            launch {
                val este = llegada
                delay(DURACION_MS.toLong())
                if (llegada == este) actual = null
            }
        }
    }
    AnimatedVisibility(
        visible = actual != null, modifier = modifier,
        enter = slideInVertically(spring(dampingRatio = 0.7f, stiffness = 300f)) { -it * 2 } + fadeIn(tween(200)),
        exit = slideOutVertically(tween(260, easing = Suave)) { -it * 2 } + fadeOut(tween(200)),
    ) {
        ultimo?.let { r -> key(llegada) { TarjetaRegistro(r) { actual = null } } }
    }
}

@Composable
private fun TarjetaRegistro(r: Avisos.Registro, cerrar: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val (titulo, color) = when (r.tipo) {
        "ingreso" -> "Ingreso registrado" to colorIngreso
        "transferencia" -> "Transferencia registrada" to colorTransferencias
        "pago_tarjeta" -> "Pago de tarjeta registrado" to colorTransferencias
        "traspaso" -> "Traspaso entre tus cuentas" to colorTransferencias
        "reembolso" -> "Devolución registrada" to colorIngreso
        else -> "Compra registrada" to cs.primary
    }
    val circulo = remember { Animatable(0f) }
    val trazo = remember { Animatable(0f) }
    val onda = remember { Animatable(0f) }
    val tiempo = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        launch { tiempo.animateTo(0f, tween(DURACION_MS, easing = LinearEasing)) }
        launch { onda.animateTo(1f, tween(900, delayMillis = 120, easing = Suave)) }
        launch { circulo.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 500f)) }
        // El ✓ empieza a dibujarse mientras el círculo todavía rebota (antes esperaba a que se calmara: ~1 s)
        delay(200)
        trazo.animateTo(1f, tween(420, easing = Suave))
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .shadow(14.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp)).background(cs.surfaceVariant)
            .clickable(onClick = cerrar),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(42.dp)) {
                val radio = size.minDimension / 2
                // Onda que se expande y se desvanece detrás del círculo
                drawCircle(color.copy(alpha = (1f - onda.value) * 0.45f), radius = radio * (1f + onda.value * 0.7f),
                    style = Stroke(width = 2.dp.toPx()))
                drawCircle(color, radius = radio * circulo.value)
                // ✓ que se dibuja de izquierda a derecha
                val check = Path().apply {
                    moveTo(size.width * 0.28f, size.height * 0.53f)
                    lineTo(size.width * 0.44f, size.height * 0.68f)
                    lineTo(size.width * 0.73f, size.height * 0.37f)
                }
                val medida = PathMeasure().apply { setPath(check, false) }
                val parcial = Path()
                medida.getSegment(0f, medida.length * trazo.value, parcial, true)
                drawPath(parcial, Color.White, style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(titulo, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(r.detalle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // Barra que se va acortando: cuánto le queda al aviso
        Box(Modifier.fillMaxWidth().height(3.dp)) {
            Box(Modifier.fillMaxWidth(tiempo.value).fillMaxHeight().background(color.copy(alpha = 0.8f)))
        }
    }
}
