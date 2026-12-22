package cl.gastos.app

import cl.gastos.app.data.GastoCategoria
import cl.gastos.app.data.HistorialMes
import cl.gastos.app.data.ResumenMes
import cl.gastos.app.notificaciones.AlertasPresupuesto
import cl.gastos.app.ui.desdePrimerMesConDatos
import org.junit.Assert.assertEquals
import org.junit.Test

class MejorasTest {

    private fun cat(nombre: String, total: Double, presupuesto: Double?) =
        GastoCategoria(nombre, total, 1, 0.0, null, presupuesto, false)

    @Test
    fun alertaAl80YAl100PorCientoDelPresupuesto() {
        val r = ResumenMes("2026-11", 0.0, 0.0, null, 0.0, 0, listOf(
            cat("Comida y delivery", 65_000.0, 25_000.0),   // pasado → 100
            cat("Transporte", 8_500.0, 10_000.0),          // 85% → 80
            cat("Supermercado", 5_000.0, 10_000.0),        // 50% → nada
            cat("Otros", 9_999.0, null),                    // sin presupuesto → nada
        ), null, null, null, null, null)
        assertEquals(listOf("Comida y delivery" to 100, "Transporte" to 80),
            AlertasPresupuesto.umbrales(r).map { it.first to it.second })
    }

    @Test
    fun graficoEmpiezaEnElPrimerMesConDatos() {
        val h = listOf(HistorialMes("2026-06", 0.0, 0.0), HistorialMes("2026-07", 0.0, 0.0),
            HistorialMes("2026-10", 0.0, 0.0), HistorialMes("2026-11", 197_875.0, 225_000.0))
        assertEquals(listOf("2026-11"), desdePrimerMesConDatos(h).map { it.mes })
        assertEquals(listOf("2026-06"), desdePrimerMesConDatos(h.take(1)).map { it.mes })   // todo vacío: queda uno
        val conHueco = listOf(HistorialMes("2026-09", 1.0, 0.0), HistorialMes("2026-10", 0.0, 0.0), HistorialMes("2026-11", 2.0, 0.0))
        assertEquals(3, desdePrimerMesConDatos(conHueco).size)   // los meses vacíos del medio se mantienen
    }
}
