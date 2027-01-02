package cl.gastos.app

import cl.gastos.app.data.CobrosFijos
import cl.gastos.app.data.Meta
import cl.gastos.app.data.Recomendacion
import cl.gastos.app.data.Transaccion
import cl.gastos.app.ui.csvDeMovimientos
import cl.gastos.app.ui.dosConsejos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Lógica de las funciones de la versión 0.9.6 que corre en el teléfono (sin servidor). */
class NuevasFuncionesTest {

    private val zona = ZoneId.of("America/Santiago")
    private var id = 1L

    private fun gasto(mes: YearMonth, dia: Int, monto: Double, nombre: String, categoria: String) = Transaccion(
        id = id++, fecha = mes.atDay(dia).atTime(12, 0).atZone(zona).toOffsetDateTime().toString(), monto = monto,
        moneda = "CLP", comercio = nombre.uppercase(), categoria = categoria, tarjeta = null, tipo = "gasto", nombre = nombre,
    )

    // ---------------------------------------------------------------- cobros fijos

    @Test
    fun detectaUnCobroMensualYCalculaElProximo() {
        val hoy = LocalDate.of(2026, 11, 25)
        val nov = YearMonth.of(2026, 11)
        val porMes = (0L..3L).associate { k ->
            val m = nov.minusMonths(k)
            m to listOf(gasto(m, 3, 9_990.0, "Netflix", "Suscripciones"))
        }
        val cobros = CobrosFijos.detectar(porMes, hoy, zona)
        assertEquals(1, cobros.size)
        val c = cobros[0]
        assertEquals("Netflix", c.nombre)
        assertEquals(3, c.dia)
        assertTrue(c.pagadoEsteMes)
        assertEquals(LocalDate.of(2026, 12, 3), c.proximo)   // ya se cobró en noviembre: el próximo es en diciembre
    }

    @Test
    fun unCobroQueAunNoLlegaEsteMesQuedaPendiente() {
        val hoy = LocalDate.of(2026, 11, 25)
        val nov = YearMonth.of(2026, 11)
        val porMes = mapOf(
            nov to emptyList(),
            nov.minusMonths(1) to listOf(gasto(nov.minusMonths(1), 27, 14_500.0, "Smart Fit", "Suscripciones")),
            nov.minusMonths(2) to listOf(gasto(nov.minusMonths(2), 28, 14_500.0, "Smart Fit", "Suscripciones")),
        )
        val c = CobrosFijos.detectar(porMes, hoy, zona).single()
        assertFalse(c.pagadoEsteMes)
        assertEquals(LocalDate.of(2026, 11, 28), c.proximo)   // días 27 y 28: se toma la mediana
    }

    @Test
    fun noConfundeComprasFrecuentesNiDiasDistintosConCobrosFijos() {
        val hoy = LocalDate.of(2026, 11, 25)
        val nov = YearMonth.of(2026, 11)
        val porMes = (1L..3L).associate { k ->
            val m = nov.minusMonths(k)
            m to listOf(
                // Farmacia: todos los meses, pero cada vez en un día distinto
                gasto(m, (5 + k * 8).toInt(), 12_000.0, "Cruz Verde", "Salud"),
                // Bar: 3 veces al mes (consumo frecuente)
                gasto(m, 5, 15_000.0, "Bar", "Entretenimiento"), gasto(m, 12, 15_000.0, "Bar", "Entretenimiento"),
                gasto(m, 19, 15_000.0, "Bar", "Entretenimiento"),
                // Supermercado: del día a día, nunca es "cobro fijo"
                gasto(m, 10, 50_000.0, "Lider", "Supermercado"),
                // Monto muy distinto cada mes
                gasto(m, 8, 10_000.0 * k, "Tienda", "Otros"),
            )
        }
        assertTrue(CobrosFijos.detectar(porMes, hoy, zona).isEmpty())
    }

    @Test
    fun unaSuscripcionConocidaApareceDesdeElPrimerCobro() {
        val dic = YearMonth.of(2026, 12)
        val porMes = mapOf(dic to listOf(
            gasto(dic, 6, 9_990.0, "Netflix", "Suscripciones"),
            // Compra suelta en la misma categoría: con una sola vez no se sabe si se repite
            gasto(dic, 18, 1_000.0, "Tienda Online", "Suscripciones"),
            // El plan se distingue de los pedidos de la misma app
            gasto(dic, 12, 4_500.0, "PedidosYa Plus", "Suscripciones").copy(nombre = "PedidosYa"),
            gasto(dic, 14, 9_000.0, "PedidosYa", "Comida y delivery"),
        ))
        val cobros = CobrosFijos.detectar(porMes, LocalDate.of(2027, 1, 1), zona)
        assertEquals(listOf("Netflix", "PedidosYa"), cobros.map { it.nombre })
        val c = cobros.first()
        assertTrue(c.vistoUnaVez)
        assertFalse(c.pagadoEsteMes)
        assertEquals(LocalDate.of(2027, 1, 6), c.proximo)
        // El mismo mes del primer cobro ya aparece, con el próximo al mes siguiente
        assertEquals(LocalDate.of(2027, 1, 6), CobrosFijos.detectar(porMes, LocalDate.of(2026, 12, 20), zona).first { it.nombre == "Netflix" }.proximo)
        // Si pasó la fecha y no se volvió a cobrar (se canceló), deja de mostrarse
        assertTrue(CobrosFijos.detectar(porMes, LocalDate.of(2027, 1, 25), zona).isEmpty())
    }

    @Test
    fun elCobroDeEsteMesCuentaParaLosDosMeses() {
        val ene = YearMonth.of(2027, 1)
        val porMes = listOf(ene, ene.minusMonths(1)).associateWith { listOf(gasto(it, 4, 8_000.0, "Revista Digital", "Suscripciones")) }
        val c = CobrosFijos.detectar(porMes, LocalDate.of(2027, 1, 10), zona).single()
        assertTrue(c.pagadoEsteMes)
        assertFalse(c.vistoUnaVez)
        assertEquals(LocalDate.of(2027, 2, 4), c.proximo)
    }

    // ---------------------------------------------------------------- metas de ahorro

    @Test
    fun metaCalculaCuantoApartarAlMes() {
        val m = Meta("1", "Vacaciones", objetivo = 300_000, ahorrado = 0, fechaLimite = "2027-04-30")
        assertEquals(50_000L, m.porMes(LocalDate.of(2026, 11, 25)))   // nov a abr = 6 meses
        assertEquals(0.25f, m.copy(ahorrado = 75_000).progreso, 0.001f)
        assertNull(m.copy(ahorrado = 300_000).porMes(LocalDate.of(2026, 11, 25)))   // ya cumplida
        assertNull(m.copy(fechaLimite = null).porMes())
    }

    // ---------------------------------------------------------------- 2 consejos

    @Test
    fun siempreDosConsejosConElPersonalizadoPrimero() {
        val hoy = LocalDate.of(2026, 11, 25)
        val sinNada = dosConsejos(emptyList(), null, hoy)
        assertEquals(2, sinNada.size)
        assertTrue(sinNada.all { it.tipo == "EDUCACION" })
        assertTrue(sinNada[0].titulo != sinNada[1].titulo)

        val alerta = Recomendacion("PRESUPUESTO", "alta", "Te pasaste", "…", 1000.0)
        val conUno = dosConsejos(listOf(alerta, alerta.copy(titulo = "Otro")), null, hoy)
        assertEquals(listOf("PRESUPUESTO", "EDUCACION"), conUno.map { it.tipo })
        assertEquals("Te pasaste", conUno[0].titulo)
    }

    @Test
    fun elConsejoDelDiaCambiaDeUnDiaAOtro() {
        val a = dosConsejos(emptyList(), null, LocalDate.of(2026, 11, 25))[0].titulo
        val b = dosConsejos(emptyList(), null, LocalDate.of(2026, 11, 26))[0].titulo
        assertTrue(a != b)
    }

    // ---------------------------------------------------------------- exportar a Excel

    @Test
    fun csvParaExcelConBomSignosYComillasEscapadas() {
        val nov = YearMonth.of(2026, 11)
        val csv = csvDeMovimientos(listOf(
            gasto(nov, 10, 8_500.0, "Feria \"Don Juan\"", "Supermercado").copy(origen = "manual"),
            Transaccion(99, nov.atDay(1).atTime(9, 0).atZone(zona).toOffsetDateTime().toString(), 1_150_000.0, "CLP",
                "SUELDO", "Ingresos", null, "ingreso", "Sueldo", "notificacion"),
        ))
        assertTrue(csv.startsWith("﻿Fecha;Tipo;Monto;Moneda;Comercio;Categoría;Origen"))
        val filas = csv.removePrefix("﻿").split("\r\n")
        assertEquals(3, filas.size)
        assertTrue(filas[1], filas[1].contains("\"Ingreso\";1150000;"))   // ordenado por fecha: el sueldo (día 1) primero
        assertTrue(filas[2], filas[2].contains("\"Gasto\";-8500;"))
        assertTrue(filas[2], filas[2].contains("\"Feria \"\"Don Juan\"\"\""))   // comillas escapadas para Excel
        assertTrue(filas[2], filas[2].endsWith("\"Manual\""))
    }
}
