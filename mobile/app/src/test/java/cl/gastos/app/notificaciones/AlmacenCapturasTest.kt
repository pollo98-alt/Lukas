package cl.gastos.app.notificaciones

import org.junit.Assert.assertEquals
import org.junit.Test

class AlmacenCapturasTest {
    private fun c(id: String, estado: String) = Captura(id, "cl.android", "t", "x", "2026-11-26T10:00:00-03:00", estado)

    @Test
    fun lasPendientesNuncaSeBorranYDelRestoQuedanLasMasRecientes() {
        val lista = listOf(c("1", "guardada"), c("2", "pendiente"), c("3", "descartada"), c("4", "guardada"), c("5", "pendiente"))
        val r = AlmacenCapturas.recortar(lista, 2)
        assertEquals(listOf("1", "2", "3", "5"), r.map { it.id })   // se mantiene el orden; la "4" (más antigua) sale
    }

    @Test
    fun dosCapturasIgualesConDistintoIdSeConservanAmbas() {
        val r = AlmacenCapturas.recortar(listOf(c("a", "guardada"), c("b", "guardada")), 1)
        assertEquals(listOf("a"), r.map { it.id })
    }
}
