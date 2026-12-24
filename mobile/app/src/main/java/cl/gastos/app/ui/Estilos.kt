package cl.gastos.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** Separaciones de la app. Un solo lugar para que todas las pantallas respiren igual. */
object Espacio {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
}

/** Esquinas: cuanto más importante la tarjeta, más redonda. */
object Forma {
    val fila = RoundedCornerShape(14.dp)
    val tarjeta = RoundedCornerShape(20.dp)
    val campo = RoundedCornerShape(24.dp)
    val principal = RoundedCornerShape(28.dp)
    val pastilla = RoundedCornerShape(50)
}

/**
 * ¿Falta ancho para el texto? Depende de la pantalla Y del tamaño de letra: un teléfono normal con letra grande tiene
 * el mismo problema que uno chico. La barra de pestañas completa necesita unos 380 dp.
 */
fun faltaAncho(anchoDp: Int, escalaLetra: Float): Boolean = anchoDp / escalaLetra < 380f

@Composable
fun faltaAncho(): Boolean = LocalConfiguration.current.screenWidthDp.let { faltaAncho(it, LocalDensity.current.fontScale) }

/** Colores de la tarjeta principal. EstilosTest comprueba que el texto blanco se lea sobre todos ellos. */
object Marca {
    val degradado = listOf(Color(0xFF7C3AED), Color(0xFF4F46E5), Color(0xFF0C6B85))
    val luz1 = Color.White.copy(alpha = 0.06f)
    val luz2 = Color.White.copy(alpha = 0.04f)
    /** Degradado suave de las tarjetas: les da volumen frente al fondo. */
    val tarjetaClara = listOf(Color(0xFFFFFFFF), Color(0xFFF8F6FF))
    val tarjetaOscura = listOf(Color(0xFF2B2850), Color(0xFF1F2A3D))
    val sombra = Color(0xFF6D4CFF)
    /** Turquesa: segundo color, solo para lo importante (hoy y el saldo). */
    val turquesa = Color(0xFF5EEAD4)
    fun tintaSaldo(oscuro: Boolean) = if (oscuro) turquesa else Color(0xFF0F766E)
    /** Fondo de etiquetas y del panel de datos. */
    val velo = Color.Black.copy(alpha = 0.18f)
}

/** Porcentaje entero; una parte muy chica dice "<1%" en vez de "0%". */
fun porcentaje(parte: Double, total: Double): String {
    if (parte <= 0 || total <= 0) return "0%"
    val p = parte / total * 100
    return if (p < 1) "<1%" else "${Math.round(p)}%"
}

fun textoPendientes(n: Int): String = when (n) {
    0 -> "Todo enviado"
    1 -> "1 aviso pendiente de envío"
    else -> "$n avisos pendientes de envío"
}
