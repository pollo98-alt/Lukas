package cl.gastos.app.notificaciones

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AvisosTest {
    private fun mov(tipo: String = "gasto", monto: Double? = 64570.0, comercio: String? = "RESTAURANTE EJEMPLO SANTIAGO CHL",
                    categoria: String? = "Comida y delivery", tarjeta: String? = "1111", banco: String? = "Banco Falabella",
                    moneda: String = "CLP") = Avisos.Movimiento(tipo, monto, moneda, comercio, categoria, tarjeta, banco)

    @Test
    fun compraMuestraMontoYElNombreCompletoDelLocal() {
        val t = Avisos.textos(mov(), "RESTAURANTE EJEMPLO SANTIAGO CHL · Comida y delivery")!!
        assertEquals("✅ Compra de $64.570", t.titulo)
        assertEquals("RESTAURANTE EJEMPLO SANTIAGO CHL", t.linea)
        assertEquals("En: RESTAURANTE EJEMPLO SANTIAGO CHL\nCategoría: Comida y delivery\nTarjeta ••1111 · Banco Falabella", t.detalle)
    }

    @Test
    fun ingresoYTransferenciaDicenDeQuienYAQuien() {
        val i = Avisos.textos(mov(tipo = "ingreso", monto = 20000.0, comercio = "Juan Pérez", categoria = null, tarjeta = null), "Ingreso de Juan Pérez")!!
        assertEquals("💰 Recibiste $20.000", i.titulo)
        assertEquals("De: Juan Pérez\nBanco Falabella", i.detalle)
        val tr = Avisos.textos(mov(monto = 60000.0, comercio = "María", categoria = "Transferencias", tarjeta = null, banco = "Banco Edwards"), null)!!
        assertEquals("💸 Transferiste $60.000", tr.titulo)
        assertEquals("A: María\nBanco Edwards", tr.detalle)
    }

    @Test
    fun dolaresYDatosIncompletos() {
        val usd = Avisos.textos(mov(monto = 12.99, moneda = "USD", comercio = "STEAM", categoria = null, tarjeta = "12ab"), null)!!
        assertEquals("✅ Compra de US$12,99", usd.titulo)
        assertEquals("En: STEAM\nBanco Falabella", usd.detalle)   // tarjeta inválida: no se muestra
        // Sin movimiento, sin monto o sin comercio: el aviso de siempre
        assertNull(Avisos.textos(null, "x"))
        assertNull(Avisos.textos(mov(monto = null), "x"))
        assertNull(Avisos.textos(mov(comercio = "  "), "x"))
    }

    @Test
    fun pagoDeTarjetaAclaraQueNoEsGasto() {
        val p = Avisos.textos(mov(tipo = "pago_tarjeta", monto = 150000.0, comercio = "Pago tarjeta CMR", categoria = "Pago de tarjeta", tarjeta = "3333"),
            "Pago de tarjeta (no cuenta como gasto): Pago tarjeta CMR")!!
        assertEquals("💳 Pagaste tu tarjeta: $150.000", p.titulo)
        assertEquals("No cuenta como gasto", p.linea)
        assertEquals("Pago tarjeta CMR\nNo cuenta como gasto: tus compras con la tarjeta ya están registradas\nTarjeta ••3333 · Banco Falabella", p.detalle)
    }
}
