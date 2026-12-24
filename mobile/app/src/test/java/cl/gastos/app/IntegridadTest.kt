package cl.gastos.app

import cl.gastos.app.data.Transaccion
import cl.gastos.app.data.opcionesDeTipo
import cl.gastos.app.notificaciones.AlmacenCapturas
import cl.gastos.app.notificaciones.Avisos
import cl.gastos.app.notificaciones.Captura
import cl.gastos.app.notificaciones.estadoDeCaptura
import cl.gastos.app.ui.csvDeMovimientos
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

/** Fase 1: duplicados, traspasos, devoluciones y privacidad en el teléfono. Datos inventados. */
class IntegridadTest {
    private fun t(tipo: String?, monto: Double = 10_000.0, comercio: String = "TIENDA PRUEBA", devuelto: Double? = null, original: String? = null) =
        Transaccion(1, "2026-12-10T12:00:00-03:00", monto, "CLP", comercio, "Otros", null, tipo, reembolsado = devuelto, tipoOriginal = original)

    @Test
    fun soloLosGastosSumanYSeLesDescuentaLoDevuelto() {
        assertTrue(t("gasto").esGasto)
        assertTrue(t(null).esGasto)
        listOf("ingreso", "pago_tarjeta", "traspaso", "reembolso", "tipo_futuro").forEach { assertFalse(it, t(it).esGasto) }
        assertEquals(7_000.0, t("gasto", devuelto = 3_000.0).gastoNeto, 0.0)
        assertEquals(0.0, t("gasto", devuelto = 12_000.0).gastoNeto, 0.0)
        assertEquals(0.0, t("traspaso").gastoNeto, 0.0)
    }

    @Test
    fun unaRespuestaDelServidorAnteriorSeLeeSinCamposNuevos() {
        val m = Gson().fromJson("""{"id":5,"fecha":"2026-12-10T12:00:00-03:00","monto":500,"moneda":"CLP","comercio":"X","tipo":"gasto"}""", Transaccion::class.java)
        assertEquals(0, m.avisosUnidos)
        assertEquals(500.0, m.gastoNeto, 0.0)
        assertEquals(null, m.posibleDuplicadoDe)
    }

    @Test
    fun soloSeOfrecenLosCambiosQueElServidorAcepta() {
        fun op(tipo: String, original: String? = null) = opcionesDeTipo(t(tipo, original = original)).map { it.first }
        assertEquals(listOf("traspaso"), op("gasto"))
        assertEquals(listOf("gasto"), op("traspaso", "gasto"))
        assertEquals(listOf("traspaso", "reembolso"), op("ingreso"))
        assertEquals(listOf("ingreso", "reembolso"), op("traspaso", "ingreso"))
        assertEquals(listOf("ingreso", "traspaso"), op("reembolso"))
        assertEquals(listOf("gasto", "ingreso"), op("traspaso"))
        assertEquals(emptyList<String>(), op("pago_tarjeta"))
    }

    @Test
    fun unAvisoUnidoNoSeMuestraComoError() {
        assertEquals("guardada", estadoDeCaptura(true, "guardado"))
        assertEquals("guardada", estadoDeCaptura(true, null))   // flujo anterior de n8n
        assertEquals("unida", estadoDeCaptura(false, "unido"))
        assertEquals("descartada", estadoDeCaptura(false, "descartado"))
        assertEquals("descartada", estadoDeCaptura(false, null))
    }

    @Test
    fun losAvisosDicenTraspasoYDevolucion() {
        val tr = Avisos.textos(Avisos.Movimiento("traspaso", 50_000.0, "CLP", "Traspaso entre mis cuentas", "Traspaso propio", null, null), null)!!
        assertEquals("🔁 Traspaso entre tus cuentas: $50.000", tr.titulo)
        assertEquals("No es gasto ni ingreso", tr.linea)
        val d = Avisos.textos(Avisos.Movimiento("reembolso", 9_990.0, "CLP", "TIENDA PRUEBA", "Devoluciones", null, null), null)!!
        assertEquals("↩️ Te devolvieron $9.990", d.titulo)
        assertEquals("De: TIENDA PRUEBA", d.detalle)
    }

    @Test
    fun elArchivoDeExcelNoEjecutaFormulasYDistingueLosTipos() {
        val malo = "=HYPERLINK(\"http://x\")"
        val filas = csvDeMovimientos(listOf(t("gasto", comercio = malo), t("traspaso"), t("reembolso"))).split("\r\n")
        assertTrue(filas[1], filas[1].contains("\"'=HYPERLINK"))
        assertTrue(filas[1], filas[1].contains(";-10000;"))   // el monto sigue siendo un número
        assertTrue(filas[2], filas[2].contains("\"Traspaso propio\";0;") || filas[2].contains("\"Traspaso propio\";10000;"))
        assertTrue(filas[3], filas[3].contains("\"Devolución\";10000;"))
        listOf("+1", "-1", "@x").forEach { assertTrue(csvDeMovimientos(listOf(t("gasto", comercio = it))).contains("\"'$it\"")) }
    }

    @Test
    fun laColaSeGuardaCifradaYLeeLaAnteriorSinPerderPendientes() {
        val cifrar = { s: String -> s.reversed() }
        val json = """[{"id":"a","estado":"pendiente"}]"""
        val guardado = AlmacenCapturas.codificar(json, cifrar)
        assertFalse(guardado.contains("pendiente"))
        assertEquals(json, AlmacenCapturas.decodificar(guardado, cifrar))
        assertEquals(json, AlmacenCapturas.decodificar(json, cifrar))   // archivo de la versión anterior, sin cifrar
        assertTrue(AlmacenCapturas.sinCifrar(json))
        assertFalse(AlmacenCapturas.sinCifrar(guardado))
        // Si el teléfono no puede cifrar en ese momento, no se pierde el aviso
        assertEquals(json, AlmacenCapturas.codificar(json) { throw IllegalStateException("Keystore ocupado") })
    }

    @Test
    fun unAvisoQueLlevaMasDeUnDiaSinEnviarseQuedaPorRevisar() {
        val ahora = OffsetDateTime.parse("2026-12-23T12:00:00-03:00")
        fun c(id: String, estado: String, fecha: String) = Captura(id, "cl.android", "t", "x", fecha, estado)
        val l = listOf(c("1", "pendiente", "2026-12-22T11:00:00-03:00"), c("2", "pendiente", "2026-12-23T11:00:00-03:00"),
            c("3", "guardada", "2026-12-20T11:00:00-03:00"), c("4", "pendiente", "fecha rara"))
        assertEquals(listOf("1"), AlmacenCapturas.porRevisar(l, ahora).map { it.id })
    }
}
