package cl.gastos.app.comprobantes

import org.junit.Assert.assertEquals
import org.junit.Test

class FilasOcrTest {

    @Test
    fun uneEtiquetaYValorDeLaMismaFilaAunqueLleguenSeparados() {
        // Así entrega ML Kit un comprobante: primero la columna de etiquetas y después la de valores
        val lineas = listOf(
            LineaOcr("Transferencia Realizada", 330, 390, 370),
            LineaOcr("$2.750", 440, 540, 360),
            LineaOcr("Destinatario", 910, 960, 57),
            LineaOcr("Fecha", 1310, 1360, 57),
            LineaOcr("maria perez", 912, 962, 770),
            LineaOcr("19/11/2026", 1308, 1358, 790),
        )
        assertEquals(
            "Transferencia Realizada\n$2.750\nDestinatario | maria perez\nFecha | 19/11/2026",
            FilasOcr.ordenar(lineas),
        )
    }

    @Test
    fun ignoraLineasVaciasYOrdenaDeIzquierdaADerecha() {
        val lineas = listOf(
            LineaOcr("000123456789", 1470, 1520, 730),
            LineaOcr("  ", 1000, 1010, 10),
            LineaOcr("Nº de operación", 1472, 1518, 57),
        )
        assertEquals("Nº de operación | 000123456789", FilasOcr.ordenar(lineas))
    }
}
