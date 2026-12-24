package cl.gastos.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale

val esCL: Locale = Locale.forLanguageTag("es-CL")
/** Monto en pesos, siempre visible (notificaciones y lo que tú escribes en un campo). */
fun clpReal(v: Double): String = (if (v < 0) "-$" else "$") + NumberFormat.getIntegerInstance(esCL).format(Math.round(kotlin.math.abs(v)))

/** Con el ojo de Inicio activado. Es estado de Compose: al cambiarlo se redibuja todo lo que muestra montos. */
var montosOcultos by mutableStateOf(false)
private const val OCULTO = "$ ••••"
private val MONTO_EN_TEXTO = Regex("""(?:US)?\$\s?\d[\d.,]*""")

/** Monto en pesos para la pantalla: respeta el ojo de Inicio. */
fun clp(v: Double): String = if (montosOcultos) OCULTO else clpReal(v)

/** Oculta los montos dentro de un texto que viene del servidor (consejos). */
fun ocultarMontos(texto: String): String = if (montosOcultos) MONTO_EN_TEXTO.replace(texto) { OCULTO } else texto

/**
 * Evita que un monto se corte entre líneas ("(+" al final de una línea y "$23.493)" en la siguiente):
 * une el signo con el "$" usando un carácter invisible que no permite cortar (U+2060).
 */
fun sinCortes(texto: String): String = SIGNO_MONTO.replace(texto) { it.groupValues[1] + "\u2060$" }
private val SIGNO_MONTO = Regex("""([+\-−(])\s?\$""")

// ---------------------------------------------------------------- colores de marca

val EsquemaClaro = lightColorScheme(
    primary = Color(0xFF1C5CAB), onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E6FF), onPrimaryContainer = Color(0xFF0A2A55),
    secondary = Color(0xFF0F7A55), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6E6FF), onSecondaryContainer = Color(0xFF0A2A55),
    tertiary = Color(0xFFB4501F), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFDE4D7), onTertiaryContainer = Color(0xFF3D1605),
    background = Color(0xFFF0F5FC), onBackground = Color(0xFF0B0B0B),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF0B0B0B),
    // Diálogos y menús: sin esto Material los pinta lila, que no es un color de Lukas
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFCFCFB), surfaceContainer = Color(0xFFF8F8F6),
    surfaceContainerHigh = Color(0xFFFCFCFB), surfaceContainerHighest = Color(0xFFEBEAE6),
    surfaceVariant = Color(0xFFEBEAE6), onSurfaceVariant = Color(0xFF52514E),
    outline = Color(0xFFC9C8C2), outlineVariant = Color(0xFFE2E1DC),
    error = Color(0xFFB3261E), errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
)

val EsquemaOscuro = darkColorScheme(
    primary = Color(0xFFA8C8FF), onPrimary = Color(0xFF0A2A55),
    primaryContainer = Color(0xFF1F4C87), onPrimaryContainer = Color(0xFFD6E6FF),
    secondary = Color(0xFF5FD3A6), onSecondary = Color(0xFF05301F),
    secondaryContainer = Color(0xFF1F4C87), onSecondaryContainer = Color(0xFFD6E6FF),
    tertiary = Color(0xFFF2A377), onTertiary = Color(0xFF3D1605),
    tertiaryContainer = Color(0xFF7A3413), onTertiaryContainer = Color(0xFFFDE4D7),
    background = Color(0xFF0F131A), onBackground = Color(0xFFF0EFEC),
    surface = Color(0xFF181D26), onSurface = Color(0xFFF0EFEC),
    surfaceContainerLowest = Color(0xFF0E0E0D), surfaceContainerLow = Color(0xFF1A1A19), surfaceContainer = Color(0xFF1F1F1E),
    surfaceContainerHigh = Color(0xFF242423), surfaceContainerHighest = Color(0xFF2F2F2D),
    surfaceVariant = Color(0xFF2A2A28), onSurfaceVariant = Color(0xFFC3C2B7),
    outline = Color(0xFF55544F), outlineVariant = Color(0xFF3A3A37),
    error = Color(0xFFF2B8B5), errorContainer = Color(0xFF8C1D18), onErrorContainer = Color(0xFFF9DEDC),
)

private val Tipografia = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.Bold),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        // Material separa mucho las letras del texto normal: más juntas se leen mejor y caben más
        bodyLarge = t.bodyLarge.copy(letterSpacing = 0.1.sp),
        bodyMedium = t.bodyMedium.copy(letterSpacing = 0.1.sp),
        bodySmall = t.bodySmall.copy(letterSpacing = 0.1.sp),
    )
}

@Composable
fun TemaGastos(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) EsquemaOscuro else EsquemaClaro,
        typography = Tipografia,
        content = content,
    )
}

fun tintaIngreso(oscuro: Boolean) = if (oscuro) Color(0xFF5FD38A) else Color(0xFF1E7B34)
fun tintaAviso(oscuro: Boolean) = if (oscuro) Color(0xFFE5A92E) else Color(0xFF8A5F00)

/** Verde de "dinero que entra" (estado positivo, no es un color de serie). */
val colorIngreso: Color
    @Composable @ReadOnlyComposable get() = tintaIngreso(isSystemInDarkTheme())

// ---------------------------------------------------------------- colores de gráficos
// Paleta categórica de referencia (validada para daltonismo en claro y oscuro), en orden fijo.

private val SERIES_CLARO = listOf(
    0xFF2A78D6, 0xFFEB6834, 0xFF1BAF7A, 0xFFEDA100, 0xFFE87BA4, 0xFF008300, 0xFF6250D6, 0xFFE34948,
).map { Color(it) }
private val SERIES_OSCURO = listOf(
    0xFF3987E5, 0xFFD95926, 0xFF199E70, 0xFFC98500, 0xFFD55181, 0xFF0CA30C, 0xFF9085E9, 0xFFE66767,
).map { Color(it) }

@Composable
@ReadOnlyComposable
fun colorSerie(slot: Int): Color =
    (if (isSystemInDarkTheme()) SERIES_OSCURO else SERIES_CLARO)[slot.mod(8)]

/** Ámbar vivo para BARRAS; para texto se usa colorAviso, que sí se lee sobre blanco. */
val colorAvisoBarra = Color(0xFFF59E0B)

/** Ámbar de "cerca del límite" (80% del presupuesto). */
val colorAviso: Color
    @Composable @ReadOnlyComposable get() = tintaAviso(isSystemInDarkTheme())

/** Gris azulado para Transferencias: así no se confunde con el gris de "Resto" en el gráfico. */
val colorTransferencias: Color
    @Composable @ReadOnlyComposable get() = if (isSystemInDarkTheme()) Color(0xFF8FA3BF) else Color(0xFF5C6F8A)

/** Gris para "Resto"/"Otros": nunca se genera un color nuevo para series extra. */
val colorResto: Color
    @Composable @ReadOnlyComposable get() = if (isSystemInDarkTheme()) Color(0xFF6E6D68) else Color(0xFFA8A7A1)

/** Cada categoría tiene SIEMPRE el mismo color (el color sigue a la categoría, no a su posición). */
private val SLOT_CATEGORIA = mapOf(
    "Comida y delivery" to 0, "Supermercado" to 1, "Transporte" to 2, "Compras y retail" to 3,
    "Suscripciones" to 4, "Servicios básicos" to 5, "Entretenimiento" to 6, "Salud" to 7,
)

@Composable
@ReadOnlyComposable
fun colorCategoria(nombre: String?): Color =
    SLOT_CATEGORIA[nombre]?.let { colorSerie(it) } ?: if (nombre in listOf("Transferencias", "Pago de tarjeta", "Traspaso propio", "Devoluciones")) colorTransferencias else colorResto

fun emojiCategoria(nombre: String?): String = when (nombre) {
    "Comida y delivery" -> "🍔"
    "Supermercado" -> "🛒"
    "Transporte" -> "🚗"
    "Compras y retail" -> "🛍️"
    "Suscripciones" -> "📺"
    "Servicios básicos" -> "💡"
    "Entretenimiento" -> "🎮"
    "Salud" -> "💊"
    "Educación" -> "🎓"
    "Viajes" -> "✈️"
    "Ingresos" -> "💰"
    "Transferencias" -> "💸"
    "Pago de tarjeta" -> "💳"
    "Traspaso propio" -> "🔁"
    "Devoluciones" -> "↩️"
    else -> "📦"
}

fun emojiRecomendacion(tipo: String): String = when (tipo) {
    "PRESUPUESTO" -> "🚨"
    "PROYECCION" -> "📈"
    "BALANCE" -> "⚖️"
    "AUMENTO" -> "⬆️"
    "HORMIGA" -> "🐜"
    "FRECUENCIA" -> "🔁"
    "SUSCRIPCION" -> "📺"
    "CONCENTRACION" -> "🎯"
    else -> "💡"
}
