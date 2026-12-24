package cl.gastos.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import cl.gastos.app.ui.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Que los textos se lean: contraste mínimo 4,5 a 1 (norma WCAG AA) en los fondos de color de la app. */
class EstilosTest {
    private fun contraste(a: Color, b: Color): Float {
        val (alto, bajo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (alto + 0.05f) / (bajo + 0.05f)
    }

    @Test
    fun elTextoBlancoSeLeeEnTodaLaTarjetaPrincipal() {
        // Peor caso: los dos círculos de luz encima del color
        for (color in Marca.degradado) {
            val fondo = Marca.luz2.compositeOver(Marca.luz1.compositeOver(color))
            assertTrue("$color: ${contraste(Color.White, fondo)}", contraste(Color.White, fondo) >= 4.5f)
            val panel = Marca.velo.compositeOver(fondo)
            assertTrue("panel $color", contraste(Color.White, panel) >= 4.5f)
        }
    }

    @Test
    fun losColoresDeTextoSeLeenEnClaroYOscuro() {
        for (cs in listOf(EsquemaClaro, EsquemaOscuro)) for (fondo in listOf(cs.surface, cs.background)) {
            for ((nombre, tinta) in listOf("texto" to cs.onSurface, "secundario" to cs.onSurfaceVariant, "primario" to cs.primary, "error" to cs.error))
                assertTrue("$nombre: ${contraste(tinta, fondo)}", contraste(tinta, fondo) >= 4.5f)
        }
        for ((oscuro, cs) in listOf(false to EsquemaClaro, true to EsquemaOscuro))
            for (tinta in listOf(tintaIngreso(oscuro), tintaAviso(oscuro))) assertTrue(contraste(tinta, cs.surface) >= 4.5f)
    }

    @Test
    fun elTextoSeLeeSobreElDegradadoDeLasTarjetas() {
        for ((oscuro, cs, fondos) in listOf(Triple(false, EsquemaClaro, Marca.tarjetaClara), Triple(true, EsquemaOscuro, Marca.tarjetaOscura)))
            for (fondo in fondos) for (tinta in listOf(cs.onSurface, cs.onSurfaceVariant, cs.primary, cs.error,
                tintaIngreso(oscuro), tintaAviso(oscuro), Marca.tintaSaldo(oscuro)))
                assertTrue("$tinta sobre $fondo: ${contraste(tinta, fondo)}", contraste(tinta, fondo) >= 4.5f)
    }

    @Test
    fun unDiaGrandeNoAplastaALosDemas() {
        assertEquals(1f, alturaBarra(100.0, 100.0), 0.001f)
        assertEquals(0.5f, alturaBarra(25.0, 100.0), 0.001f)
        assertEquals(0.14f, alturaBarra(1.0, 100_000.0), 0.001f)
        assertEquals(0.08f, alturaBarra(0.0, 100.0), 0.001f)
    }

    @Test
    fun lasEtiquetasDeActividadUsanBienElSingular() {
        assertEquals("1 aviso pendiente de envío", textoPendientes(1))
        assertEquals("3 avisos pendientes de envío", textoPendientes(3))
        assertEquals("Todo enviado", textoPendientes(0))
    }

    @Test
    fun unaParteMuyChicaNoSeMuestraComoCero() {
        assertEquals("<1%", porcentaje(300.0, 100_000.0))
        assertEquals("25%", porcentaje(25.0, 100.0))
        assertEquals("0%", porcentaje(0.0, 100.0))
        assertEquals("0%", porcentaje(5.0, 0.0))
    }

    @Test
    fun reintentarQuitaSoloElIntentoFallido() {
        val chat = listOf(Mensaje("usuario", "hola"), Mensaje("ia", "ok"), Mensaje("usuario", "hola"), Mensaje("ia", "sin red", error = true))
        assertEquals(chat.take(2) to "hola", sinIntentoFallido(chat))
        assertEquals(null, sinIntentoFallido(chat.take(2)))
        assertEquals(null, sinIntentoFallido(emptyList()))
    }

    @Test
    fun laLetraGrandeCuentaComoPantallaAngosta() {
        assertEquals(false, faltaAncho(411, 1f))
        assertEquals(true, faltaAncho(411, 1.3f))
        assertEquals(true, faltaAncho(320, 1f))
        assertEquals(false, faltaAncho(800, 1.3f))
    }
}

class UltimosDiasTest {
    private val zona = java.time.ZoneId.of("America/Santiago")
    private val mes = java.time.YearMonth.of(2026, 12)

    @Test
    fun noInventaDiasDelMesAnteriorNiDeOtrosMeses() {
        assertEquals(List(7) { 0.0 }, gastoUltimosDias(emptyList(), mes, java.time.LocalDate.of(2026, 12, 23), zona))
        assertEquals(3, gastoUltimosDias(emptyList(), mes, java.time.LocalDate.of(2026, 12, 3), zona).size)
        assertTrue(gastoUltimosDias(emptyList(), mes, java.time.LocalDate.of(2026, 12, 1), zona).isEmpty())
        assertTrue(gastoUltimosDias(emptyList(), mes, java.time.LocalDate.of(2027, 1, 5), zona).isEmpty())
    }
}
