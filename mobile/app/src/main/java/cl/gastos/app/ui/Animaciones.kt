package cl.gastos.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Curva suave para casi todas las animaciones de la app (desacelera al final). */
val Suave: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * Entrada escalonada: el elemento aparece subiendo y desvaneciéndose, con un pequeño retraso
 * según su posición. Solo se anima la primera vez que aparece (no al volver a hacer scroll).
 */
fun Modifier.entradaEscalonada(indice: Int, retrasoMs: Int = 60): Modifier = composed {
    val progreso = rememberSaveable { mutableFloatStateOf(0f) }
    val anim = remember { Animatable(progreso.floatValue) }
    val desplazamiento = with(LocalDensity.current) { 24.dp.toPx() }
    LaunchedEffect(Unit) {
        if (anim.value < 1f) {
            delay((indice.coerceAtMost(8) * retrasoMs).toLong())
            anim.animateTo(1f, tween(450, easing = Suave))
            progreso.floatValue = 1f
        }
    }
    graphicsLayer {
        alpha = anim.value
        translationY = (1f - anim.value) * desplazamiento
    }
}

/** Rebote al presionar: la tarjeta se achica un poco mientras se mantiene presionada. */
@Composable
fun rememberRebote(): Pair<MutableInteractionSource, Modifier> {
    val fuente = remember { MutableInteractionSource() }
    val presionado by fuente.collectIsPressedAsState()
    val escala by animateFloatAsState(
        targetValue = if (presionado) 0.97f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "rebote",
    )
    return fuente to Modifier.graphicsLayer { scaleX = escala; scaleY = escala }
}

/** Brillo que recorre los esqueletos de carga. */
@Composable
fun brilloCarga(): Brush {
    val base = MaterialTheme.colorScheme.surfaceVariant
    val luz = MaterialTheme.colorScheme.surface
    val t = rememberInfiniteTransition(label = "brillo")
    val x by t.animateFloat(
        initialValue = -600f, targetValue = 1400f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "x",
    )
    return Brush.linearGradient(listOf(base, luz.copy(alpha = 0.9f), base), start = Offset(x, 0f), end = Offset(x + 500f, 300f))
}

@Composable
fun BloqueEsqueleto(alto: Dp, modifier: Modifier = Modifier, ancho: Float = 1f, radio: Dp = 16.dp) {
    Box(modifier.fillMaxWidth(ancho).height(alto).clip(RoundedCornerShape(radio)).background(brilloCarga()))
}

/** Pantalla de carga con la forma de Inicio (en vez de un círculo girando). */
@Composable
fun EsqueletoInicio() {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BloqueEsqueleto(190.dp, radio = 28.dp)
        BloqueEsqueleto(22.dp, ancho = 0.45f, radio = 8.dp)
        repeat(3) { BloqueEsqueleto(84.dp, radio = 20.dp) }
        BloqueEsqueleto(22.dp, ancho = 0.35f, radio = 8.dp)
        BloqueEsqueleto(160.dp, radio = 20.dp)
    }
}

/** Tres puntos que rebotan: "el asistente está escribiendo". */
@Composable
fun PuntosEscribiendo(color: androidx.compose.ui.graphics.Color) {
    val t = rememberInfiniteTransition(label = "puntos")
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(3) { i ->
            val y by t.animateFloat(
                initialValue = 0f, targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    keyframes {
                        durationMillis = 1100
                        0f at 0 using Suave
                        1f at 220 using Suave
                        0f at 440
                        0f at 1100
                    },
                    initialStartOffset = StartOffset(i * 150),
                ),
                label = "p$i",
            )
            Box(
                Modifier.size(8.dp).graphicsLayer { translationY = -y * 10f; alpha = 0.5f + y * 0.5f }
                    .clip(CircleShape).background(color)
            )
        }
    }
}

/**
 * Monto que "cuenta" desde 0 al aparecer y desde el valor anterior cuando cambia (al actualizar o cambiar de mes).
 * Al terminar devuelve el valor exacto (el Float de la animación pierde pesos en montos muy grandes).
 */
@Composable
fun montoAnimado(valor: Double, duracionMs: Int = 900, retrasoMs: Int = 0): Double {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(valor) {
        if (retrasoMs > 0 && anim.value == 0f) delay(retrasoMs.toLong())
        anim.animateTo(valor.toFloat(), tween(duracionMs, easing = Suave))
    }
    return if (anim.isRunning) anim.value.toDouble() else valor
}

/** Progreso 0→1 con retraso (para que filas de barras crezcan una tras otra). */
@Composable
fun rememberProgresoEscalonado(clave: Any?, indice: Int, duracionMs: Int = 800, retrasoMs: Int = 70): Float {
    val anim = remember(clave) { Animatable(0f) }
    LaunchedEffect(clave) {
        delay(200L + indice.coerceAtMost(10) * retrasoMs)
        anim.animateTo(1f, tween(duracionMs, easing = Suave))
    }
    return anim.value
}

/** Progreso 0→1 que arranca al aparecer (para que los gráficos "crezcan"). */
@Composable
fun rememberProgresoEntrada(clave: Any?, duracionMs: Int = 900): Float {
    val anim = remember(clave) { Animatable(0f) }
    LaunchedEffect(clave) { launch { anim.animateTo(1f, tween(duracionMs, easing = Suave)) } }
    return anim.value
}
