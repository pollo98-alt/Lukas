package cl.gastos.app

import cl.gastos.app.notificaciones.NotificacionListener
import cl.gastos.app.ui.clp
import cl.gastos.app.ui.clpReal
import cl.gastos.app.ui.montosOcultos
import cl.gastos.app.ui.ocultarMontos
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CorreccionesTest {
    @After fun mostrarMontos() { montosOcultos = false }

    @Test
    fun ocultarMontosTapaTambienLosQueVienenDentroDeUnTexto() {
        val consejo = "Gastaste $23.493 más (US$12,99). Subió 15%."
        assertEquals("$1.500", clp(1500.0))
        assertEquals(consejo, ocultarMontos(consejo))
        montosOcultos = true
        assertFalse(clp(1500.0).contains("1"))
        assertEquals("Gastaste $ •••• más ($ ••••). Subió 15%.", ocultarMontos(consejo))
        assertEquals("$1.500", clpReal(1500.0))   // notificaciones y campos que escribes: siempre visible
    }

    @Test
    fun dosComprasIgualesSonDosPeroElMismoAvisoActualizadoEsUno() {
        val t = 1_000_000_000L
        assertFalse(NotificacionListener.esRepetida("cafe", "aviso1", t))
        assertTrue(NotificacionListener.esRepetida("cafe", "aviso1", t + 90_000))    // el banco actualizó el mismo aviso
        assertFalse(NotificacionListener.esRepetida("cafe", "aviso2", t + 60_000))   // otro aviso un minuto después: otra compra
        assertTrue(NotificacionListener.esRepetida("cafe", "aviso3", t + 65_000))    // repetido al instante con otro número
    }

    @Test
    fun escuchaALosBancosDeChileYNoAOtrasApps() {
        listOf("cl.santander.smartphone", "cl.bci.app.personas", "cl.bancochile.mi_banco", "cl.android", "com.falabella.bancoapp")
            .forEach { assertTrue(it, NotificacionListener.esPaqueteBanco(it)) }
        listOf("com.whatsapp", "cl.bci.pass", "com.falabella.falabellaApp").forEach { assertFalse(it, NotificacionListener.esPaqueteBanco(it)) }
        assertEquals("Santander", NotificacionListener.nombreApp("cl.santander.smartphone"))
    }
}
