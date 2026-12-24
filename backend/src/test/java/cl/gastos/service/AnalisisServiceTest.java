package cl.gastos.service;

import cl.gastos.model.Modelos.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.*;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AnalisisServiceTest {

    private static final ZoneId ZONA = ZoneId.of("America/Santiago");
    private final AnalisisService svc = new AnalisisService(null, "America/Santiago");
    private final List<Categoria> cats = List.of(
            new Categoria("Supermercado", null, true),
            new Categoria("Comida y delivery", BigDecimal.valueOf(50_000), false),
            new Categoria("Suscripciones", null, false),
            new Categoria("Servicios básicos", null, true),
            new Categoria("Otros", null, false));
    private long seq = 1;

    private Transaccion tx(int y, int m, int d, long monto, String comercio, String cat) {
        OffsetDateTime f = LocalDateTime.of(y, m, d, 12, 0).atZone(ZONA).toOffsetDateTime();
        return new Transaccion(seq++, f, BigDecimal.valueOf(monto), "CLP", comercio, cat, "1234", "gasto");
    }

    private Transaccion ingreso(int y, int m, int d, long monto, String remitente) {
        OffsetDateTime f = LocalDateTime.of(y, m, d, 12, 0).atZone(ZONA).toOffsetDateTime();
        return new Transaccion(seq++, f, BigDecimal.valueOf(monto), "CLP", remitente, "Ingresos", null, "ingreso");
    }

    private List<Transaccion> historial() {
        List<Transaccion> h = new ArrayList<>();
        for (int m = 8; m <= 11; m++) {
            h.add(tx(2026, m, 5, 10_990, "NETFLIX.COM", "Suscripciones"));
            h.add(tx(2026, m, 3, 35_000, "ENEL DISTRIBUCION", "Servicios básicos"));
            h.add(tx(2026, m, 10, 80_000, "LIDER EXPRESS", "Supermercado"));
            h.add(tx(2026, m, 12, 15_000 + (m % 2) * 8_000, "UBER EATS", "Comida y delivery"));
        }
        // noviembre: mucho delivery + gastos hormiga
        for (int i = 1; i <= 10; i++) {
            h.add(tx(2026, 11, i, 9_500, "PEDIDOSYA *" + i, "Comida y delivery"));
            h.add(tx(2026, 11, i, 2_500, "MAQUINA CAFE " + i, "Otros"));
        }
        return h;
    }

    @Test
    void resumenCalculaTotalesYProyeccion() {
        var r = svc.calcularResumen(YearMonth.of(2026, 11), historial(), cats, LocalDate.of(2026, 11, 15));
        // 10.990 + 35.000 + 80.000 + 23.000 + 95.000 + 25.000
        assertEquals(0, BigDecimal.valueOf(268_990).compareTo(r.total()));
        assertEquals(0, BigDecimal.valueOf(140_990).compareTo(r.totalMesAnterior()));
        // Ritmo previo: 430.970 en 90 días (desde el 3 de agosto) ≈ 4.789/día; este mes 17.933/día; día 15 de 30 → mitad y mitad
        assertEquals(0, BigDecimal.valueOf(439_399).compareTo(r.proyeccionCierre()));
        assertEquals("Comida y delivery", r.porCategoria().get(0).categoria());
        assertEquals(10, r.topComercios().stream()
                .filter(c -> c.comercio().equals("PedidosYa")).findFirst().orElseThrow().cantidad());
    }

    @Test
    void variacionDelMesEnCursoComparaLosMismosDiasDelMesAnterior() {
        // Octubre: 10.000 el día 5 y 90.000 el día 25. Noviembre, al día 10: 10.000.
        var h = List.of(tx(2026, 10, 5, 10_000, "A", "Otros"), tx(2026, 10, 25, 90_000, "B", "Otros"),
                tx(2026, 11, 5, 10_000, "C", "Otros"));
        var r = svc.calcularResumen(YearMonth.of(2026, 11), h, cats, LocalDate.of(2026, 11, 10));
        assertEquals(0.0, r.variacionPct(), 0.001);   // 1 al 10 de nov vs 1 al 10 de oct (antes decía -90%)
        assertEquals(0, BigDecimal.valueOf(100_000).compareTo(r.totalMesAnterior()));   // el total anterior sigue completo
        // Un mes ya cerrado se compara completo con el anterior completo
        var oct = svc.calcularResumen(YearMonth.of(2026, 10), h, cats, LocalDate.of(2026, 11, 10));
        assertNull(oct.variacionPct());   // septiembre sin gastos
    }

    @Test
    void recomiendaRecortarDeliveryHormigaYDetectaSuscripcion() {
        var recs = svc.calcularRecomendaciones(YearMonth.of(2026, 11), historial(), cats, LocalDate.of(2026, 11, 15));
        var tipos = recs.stream().map(Recomendacion::tipo).toList();

        assertTrue(tipos.contains("PRESUPUESTO"), tipos.toString());   // delivery 118.000 > 50.000
        assertTrue(tipos.contains("AUMENTO"), tipos.toString());       // delivery vs promedio 18.333
        assertTrue(tipos.contains("HORMIGA"), tipos.toString());       // 10 cafés de $2.500
        assertTrue(tipos.contains("FRECUENCIA"), tipos.toString());    // 10 veces PedidosYa
        assertTrue(tipos.contains("PROYECCION"), tipos.toString());

        var subs = recs.stream().filter(r -> r.tipo().equals("SUSCRIPCION")).map(Recomendacion::titulo).toList();
        assertEquals(List.of("Cobro recurrente: Netflix"), subs);  // ENEL es esencial: no se sugiere cortarlo
        assertEquals("alta", recs.get(0).nivel());
    }

    @Test
    void ingresosNoCuentanComoGastoYSeSumanPorRemitente() {
        List<Transaccion> h = new ArrayList<>(historial());
        h.add(ingreso(2026, 11, 2, 100_000, "JUAN PEREZ"));
        h.add(ingreso(2026, 11, 9, 50_000, "JUAN PEREZ"));
        h.add(ingreso(2026, 11, 10, 30_000, "MARIA SOTO"));
        h.add(ingreso(2026, 10, 10, 20_000, "MARIA SOTO"));
        var r = svc.calcularResumen(YearMonth.of(2026, 11), h, cats, LocalDate.of(2026, 11, 15));

        assertEquals(0, BigDecimal.valueOf(268_990).compareTo(r.total()));          // gastos sin cambios
        assertEquals(0, BigDecimal.valueOf(180_000).compareTo(r.totalIngresos()));
        assertEquals(0, BigDecimal.valueOf(20_000).compareTo(r.ingresosMesAnterior()));
        assertEquals(0, BigDecimal.valueOf(-88_990).compareTo(r.balance()));        // 180.000 - 268.990
        assertEquals("Juan Perez", r.ingresosPorRemitente().get(0).comercio());
        assertEquals(0, BigDecimal.valueOf(150_000).compareTo(r.ingresosPorRemitente().get(0).total()));
        assertTrue(r.porCategoria().stream().noneMatch(c -> c.categoria().equals("Ingresos")));

        var tipos = svc.calcularRecomendaciones(YearMonth.of(2026, 11), h, cats, LocalDate.of(2026, 11, 15))
                .stream().map(Recomendacion::tipo).toList();
        assertTrue(tipos.contains("BALANCE"), tipos.toString());
    }

    @Test
    void sinMovimientosNoHayRecomendaciones() {
        assertTrue(svc.calcularRecomendaciones(YearMonth.of(2026, 11), List.of(), cats, LocalDate.of(2026, 11, 15))
                .isEmpty());
    }

    @Test
    void formateaPesosChilenos() {
        assertEquals("$1.234.567", AnalisisService.clp(BigDecimal.valueOf(1_234_567)));
    }

    private Transaccion transferencia(int y, int m, int d, long monto, String a) {
        OffsetDateTime f = LocalDateTime.of(y, m, d, 12, 0).atZone(ZONA).toOffsetDateTime();
        return new Transaccion(seq++, f, BigDecimal.valueOf(monto), "CLP", a, "Transferencias", null, "gasto");
    }

    @Test
    void transferenciasSeCuentanAparteYNoSonGastosHormigaNiFrecuentes() {
        List<Transaccion> h = new ArrayList<>();
        for (int i = 1; i <= 9; i++) h.add(transferencia(2026, 11, i, 1_000, "Nicolas Bona"));
        h.add(tx(2026, 11, 10, 5_000, "PAYU UBER TRIP SANTIAGO CHL", "Transporte"));
        var r = svc.calcularResumen(YearMonth.of(2026, 11), h, cats, LocalDate.of(2026, 11, 15));
        assertEquals(1, r.cantidadCompras());
        assertEquals(9, r.cantidadTransferencias());
        assertEquals("Uber", r.topComercios().stream().filter(c -> c.cantidad() == 1).findFirst().orElseThrow().comercio());
        var tipos = svc.calcularRecomendaciones(YearMonth.of(2026, 11), h, cats, LocalDate.of(2026, 11, 15))
                .stream().map(Recomendacion::tipo).toList();
        assertFalse(tipos.contains("HORMIGA"), tipos.toString());
        assertFalse(tipos.contains("FRECUENCIA"), tipos.toString());
    }

    @Test
    void variosPresupuestosExcedidosSonUnSoloConsejoYUnExcesoLeveNoEsRojo() {
        List<Categoria> conLimites = List.of(
                new Categoria("Comida y delivery", BigDecimal.valueOf(10_000), false),
                new Categoria("Transporte", BigDecimal.valueOf(10_000), false),
                new Categoria("Otros", BigDecimal.valueOf(100_000), false));
        List<Transaccion> h = List.of(
                tx(2026, 11, 2, 30_000, "PEDIDOSYA", "Comida y delivery"),
                tx(2026, 11, 3, 11_000, "UBER", "Transporte"));
        var recs = svc.calcularRecomendaciones(YearMonth.of(2026, 11), h, conLimites, LocalDate.of(2026, 11, 15))
                .stream().filter(x -> x.tipo().equals("PRESUPUESTO")).toList();
        assertEquals(1, recs.size());
        assertEquals("Te pasaste del presupuesto en 2 categorías", recs.get(0).titulo());
        assertTrue(recs.get(0).mensaje().contains("sugerido"), recs.get(0).mensaje());

        var leve = svc.calcularRecomendaciones(YearMonth.of(2026, 11), List.of(tx(2026, 11, 3, 11_000, "UBER", "Transporte")),
                conLimites, LocalDate.of(2026, 11, 15)).stream().filter(x -> x.tipo().equals("PRESUPUESTO")).findFirst().orElseThrow();
        assertEquals("media", leve.nivel());   // 10% de exceso: aviso, no alarma
    }

    @Test
    void presupuestoSugeridoSegunHistorialOProyeccion() {
        // Con meses anteriores: promedio de delivery = (15.000+23.000+15.000)/3 ≈ 17.667 → +10% = 19.433 → $20.000
        var r = svc.calcularResumen(YearMonth.of(2026, 11), historial(), cats, LocalDate.of(2026, 11, 15));
        var delivery = r.porCategoria().stream().filter(c -> c.categoria().equals("Comida y delivery")).findFirst().orElseThrow();
        assertEquals(0, BigDecimal.valueOf(20_000).compareTo(delivery.presupuestoSugerido()));
        // Sin historial: proyección del mes (10.000 al día 10 de 30 → 30.000) +10% → $35.000
        var solo = svc.calcularResumen(YearMonth.of(2026, 11), List.of(tx(2026, 11, 5, 10_000, "UBER", "Transporte")),
                cats, LocalDate.of(2026, 11, 10));
        assertEquals(0, BigDecimal.valueOf(35_000).compareTo(solo.porCategoria().get(0).presupuestoSugerido()));
    }

    // ---------------------------------------------------------------- umbrales exactos de los consejos

    private List<String> tipos(List<Transaccion> h, LocalDate hoy) {
        return svc.calcularRecomendaciones(YearMonth.of(2026, 10), h, cats, hoy).stream().map(Recomendacion::tipo).toList();
    }

    private static final LocalDate DESPUES = LocalDate.of(2026, 11, 26);   // octubre ya cerrado: sin proyección

    @Test
    void gastosHormigaDesde8ComprasDeMenosDe5000() {
        List<Transaccion> h = new ArrayList<>();
        for (int i = 1; i <= 7; i++) h.add(tx(2026, 10, i, 4_999, "KIOSCO " + i, "Otros"));
        h.add(tx(2026, 10, 20, 5_000, "KIOSCO X", "Otros"));           // 5.000 justo: no es hormiga
        h.add(tx(2026, 10, 21, 100, "LIDER", "Supermercado"));        // esencial: no cuenta
        assertFalse(tipos(h, DESPUES).contains("HORMIGA"));
        h.add(tx(2026, 10, 22, 4_999, "KIOSCO 8", "Otros"));
        var recs = svc.calcularRecomendaciones(YearMonth.of(2026, 10), h, cats, DESPUES);
        var hormiga = recs.stream().filter(r -> r.tipo().equals("HORMIGA")).findFirst().orElseThrow();
        assertEquals(new BigDecimal("19996"), hormiga.ahorroPotencialMensual(), "mitad de 8 × 4.999");
        assertTrue(hormiga.titulo().contains("8 compras"));
    }

    @Test
    void comercioFrecuenteDesde8VecesYNoEsencial() {
        List<Transaccion> h = new ArrayList<>();
        for (int i = 1; i <= 7; i++) h.add(tx(2026, 10, i, 6_000, "STARBUCKS", "Comida y delivery"));
        for (int i = 1; i <= 9; i++) h.add(tx(2026, 10, i, 6_000, "LIDER", "Supermercado"));
        assertFalse(tipos(h, DESPUES).contains("FRECUENCIA"), "7 veces no basta y el súper es esencial");
        h.add(tx(2026, 10, 9, 6_000, "STARBUCKS", "Comida y delivery"));
        var rec = svc.calcularRecomendaciones(YearMonth.of(2026, 10), h, cats, DESPUES).stream()
                .filter(r -> r.tipo().equals("FRECUENCIA")).toList();
        assertEquals(1, rec.size());
        assertEquals(new BigDecimal("14400"), rec.get(0).ahorroPotencialMensual(), "30% de 48.000");
    }

    @Test
    void presupuestoExcedidoEsRojoSoloSobre25PorCiento() {
        // Presupuesto de delivery: 50.000. 62.500 = 25% justo → amarillo; 62.501 → rojo
        var leve = svc.calcularRecomendaciones(YearMonth.of(2026, 10),
                List.of(tx(2026, 10, 5, 62_500, "RAPPI", "Comida y delivery")), cats, DESPUES);
        assertEquals("media", leve.stream().filter(r -> r.tipo().equals("PRESUPUESTO")).findFirst().orElseThrow().nivel());
        var grave = svc.calcularRecomendaciones(YearMonth.of(2026, 10),
                List.of(tx(2026, 10, 5, 62_501, "RAPPI", "Comida y delivery")), cats, DESPUES);
        assertEquals("alta", grave.stream().filter(r -> r.tipo().equals("PRESUPUESTO")).findFirst().orElseThrow().nivel());
        // Justo en el presupuesto no es exceso
        assertFalse(tipos(List.of(tx(2026, 10, 5, 50_000, "RAPPI", "Comida y delivery")), DESPUES).contains("PRESUPUESTO"));
    }

    @Test
    void aumentoSoloSiSubeMasDe25PorCientoYMasDe10000() {
        List<Transaccion> h = new ArrayList<>(List.of(
                tx(2026, 9, 5, 40_000, "CINE", "Otros"),
                tx(2026, 10, 5, 50_000, "CINE", "Otros")));   // +25% justo → no
        assertFalse(tipos(h, DESPUES).contains("AUMENTO"));
        h.set(1, tx(2026, 10, 5, 50_001, "CINE", "Otros"));      // +25% y 10.001 más → sí
        assertTrue(tipos(h, DESPUES).contains("AUMENTO"));
        List<Transaccion> poco = List.of(tx(2026, 9, 5, 20_000, "CINE", "Otros"), tx(2026, 10, 5, 30_000, "CINE", "Otros"));
        assertFalse(tipos(poco, DESPUES).contains("AUMENTO"), "+50% pero solo 10.000 más: no vale la pena avisar");
    }

    @Test
    void concentracionDesde30PorCientoYCincoCompras() {
        List<Transaccion> h = new ArrayList<>();
        h.add(tx(2026, 10, 1, 30_000, "BAR", "Comida y delivery"));
        for (int i = 2; i <= 5; i++) h.add(tx(2026, 10, i, 17_500, "LIDER", "Supermercado"));
        assertTrue(tipos(h, DESPUES).contains("CONCENTRACION"), "30% justo con 5 compras");
        assertFalse(tipos(h.subList(0, 4), DESPUES).contains("CONCENTRACION"), "con 4 compras no");
    }

    @Test
    void proyeccionElDia1NoMultiplicaPor31() {
        // Caso del 1 de diciembre: $155.000 gastados el día 1 (antes proyectaba 155.000 × 31 ≈ $4,8 millones)
        LocalDate dia1 = LocalDate.of(2026, 12, 1);
        List<Transaccion> h = new ArrayList<>();
        for (int d = 1; d <= 30; d++) h.add(tx(2026, 11, d, 10_000, "LIDER", "Supermercado"));   // 10.000 al día
        h.add(tx(2026, 12, 1, 155_000, "FALABELLA", "Compras y retail"));
        var r = svc.calcularResumen(YearMonth.of(2026, 12), h, cats, dia1);
        // La compra de 155.000 supera 10 veces la compra típica (10.000): cuenta una vez, pero no marca el ritmo.
        // Ritmo = 30/31 × 10.000 ≈ 9.677/día → 155.000 + 30 × 9.677 ≈ 445.323
        assertEquals(0, BigDecimal.valueOf(445_323).compareTo(r.proyeccionCierre()), r.proyeccionCierre().toString());

        // Si empezaste a usar la app a mitad de mes, cuenta solo desde el primer día con datos (no el mes entero)
        List<Transaccion> parcial = new ArrayList<>();
        for (int d = 18; d <= 30; d++) parcial.add(tx(2026, 11, d, 10_000, "LIDER", "Supermercado"));  // 13 días
        parcial.add(tx(2026, 12, 1, 155_000, "FALABELLA", "Compras y retail"));
        assertEquals(0, BigDecimal.valueOf(445_323).compareTo(
                svc.calcularResumen(YearMonth.of(2026, 12), parcial, cats, dia1).proyeccionCierre()));

        // Sin historial y con pocos días no se inventa nada: la proyección es lo gastado
        var nuevo = svc.calcularResumen(YearMonth.of(2026, 12), List.of(tx(2026, 12, 1, 155_000, "FALABELLA", "Compras y retail")),
                cats, dia1);
        assertEquals(0, BigDecimal.valueOf(155_000).compareTo(nuevo.proyeccionCierre()));
        assertEquals(0, BigDecimal.valueOf(175_000).compareTo(nuevo.porCategoria().get(0).presupuestoSugerido()));
    }

    @Test
    void proyeccionAvisaSoloSiSuperaEn10PorCientoAlMesAnterior() {
        LocalDate hoy = LocalDate.of(2026, 10, 15);   // octubre en curso (31 días)
        List<Transaccion> h = new ArrayList<>(List.of(tx(2026, 9, 5, 100_000, "LIDER", "Supermercado")));
        h.add(tx(2026, 10, 5, 51_600, "LIDER", "Supermercado"));   // proyecta ≈ 109.994 → no (bajo 10%)
        assertFalse(svc.calcularRecomendaciones(YearMonth.of(2026, 10), h, cats, hoy).stream().anyMatch(r -> r.tipo().equals("PROYECCION")));
        h.set(1, tx(2026, 10, 5, 51_700, "LIDER", "Supermercado"));  // proyecta ≈ 110.146 → sí
        assertTrue(svc.calcularRecomendaciones(YearMonth.of(2026, 10), h, cats, hoy).stream().anyMatch(r -> r.tipo().equals("PROYECCION")));
    }

    @Test
    void balanceSoloSiGastasMasDeLoQueRecibes() {
        List<Transaccion> h = new ArrayList<>(List.of(ingreso(2026, 10, 1, 50_000, "MAMA"), tx(2026, 10, 5, 50_000, "LIDER", "Supermercado")));
        assertFalse(tipos(h, DESPUES).contains("BALANCE"), "gastar lo mismo que recibes no es déficit");
        h.add(tx(2026, 10, 6, 1, "LIDER", "Supermercado"));
        var b = svc.calcularRecomendaciones(YearMonth.of(2026, 10), h, cats, DESPUES).stream().filter(r -> r.tipo().equals("BALANCE")).findFirst().orElseThrow();
        assertEquals(BigDecimal.ONE, b.ahorroPotencialMensual());
    }

    @Test
    void losConsejosVanOrdenadosPorGravedadYLuegoPorAhorro() {
        var recs = svc.calcularRecomendaciones(YearMonth.of(2026, 11), historial(), cats, LocalDate.of(2026, 11, 20));
        assertFalse(recs.isEmpty());
        var orden = java.util.Map.of("alta", 0, "media", 1, "baja", 2);
        for (int i = 1; i < recs.size(); i++) {
            var a = recs.get(i - 1); var b = recs.get(i);
            int na = orden.get(a.nivel()), nb = orden.get(b.nivel());
            assertTrue(na < nb || na == nb && a.ahorroPotencialMensual().compareTo(b.ahorroPotencialMensual()) >= 0, a + " antes de " + b);
        }
    }

    @Test
    void lasComprasEnDolaresNoEntranAlTotalEnPesos() {
        var usd = new Transaccion(999, LocalDateTime.of(2026, 10, 3, 12, 0).atZone(ZONA).toOffsetDateTime(),
                BigDecimal.valueOf(20), "USD", "STEAM", "Otros", null, "gasto");
        var r = svc.calcularResumen(YearMonth.of(2026, 10), List.of(usd, tx(2026, 10, 4, 1_000, "LIDER", "Supermercado")), cats, DESPUES);
        assertEquals(BigDecimal.valueOf(1_000), r.total());
        assertEquals(1, r.cantidadTransacciones());
    }

    @Test
    void pagoDeTarjetaNoCuentaComoGasto() {
        List<Transaccion> h = new ArrayList<>(historial());
        OffsetDateTime f = LocalDateTime.of(2026, 11, 14, 12, 0).atZone(ZONA).toOffsetDateTime();
        h.add(new Transaccion(seq++, f, BigDecimal.valueOf(500_000), "CLP", "Pago tarjeta CMR", "Pago de tarjeta", "3333", "pago_tarjeta"));
        var r = svc.calcularResumen(YearMonth.of(2026, 11), h, cats, LocalDate.of(2026, 11, 15));
        assertEquals(0, BigDecimal.valueOf(268_990).compareTo(r.total()));          // igual que sin el pago
        assertEquals(0, BigDecimal.valueOf(439_399).compareTo(r.proyeccionCierre()));
        assertEquals(0, r.totalIngresos().signum());
        assertTrue(r.porCategoria().stream().noneMatch(c -> c.categoria().equals("Pago de tarjeta")));
        assertTrue(r.topComercios().stream().noneMatch(c -> c.comercio().contains("Pago tarjeta")));
    }

    private static Transaccion mov(long id, long monto, String tipo, String cat, Long reembolsoDe) {
        return new Transaccion(id, LocalDateTime.of(2026, 11, 10, 12, 0).atZone(ZONA).toOffsetDateTime(), BigDecimal.valueOf(monto),
                "CLP", "TIENDA PRUEBA", cat, null, tipo, "notificacion", null, reembolsoDe, null, 0, null);
    }

    @Test
    void laDevolucionSeDescuentaDeSuCompraYNoEsIngreso() {
        var h = AnalisisService.netear(List.of(mov(1, 20_000, "gasto", "Otros", null), mov(2, 5_000, "reembolso", "Devoluciones", 1L),
                mov(3, 8_000, "gasto", "Otros", null), mov(4, 8_000, "reembolso", "Devoluciones", 3L)));
        var r = svc.calcularResumen(YearMonth.of(2026, 11), h, cats, DESPUES);
        assertEquals(0, BigDecimal.valueOf(15_000).compareTo(r.total()));
        assertEquals(1, r.cantidadTransacciones());   // la compra devuelta completa ya no cuenta
        assertEquals(0, r.totalIngresos().signum());
    }

    @Test
    void unTraspasoPropioNoEsIngresoNiGasto() {
        var r = svc.calcularResumen(YearMonth.of(2026, 11), AnalisisService.netear(List.of(mov(1, 90_000, "traspaso", "Traspaso propio", null),
                mov(2, 1_000, "gasto", "Otros", null))), cats, DESPUES);
        assertEquals(0, BigDecimal.valueOf(1_000).compareTo(r.total()));
        assertEquals(0, r.totalIngresos().signum());
    }

    @Test
    void lasVersionesAnterioresDeLaAppNoRecibenTiposQueSumarianComoGasto() {
        var repo = org.mockito.Mockito.mock(cl.gastos.repo.GastosRepository.class);
        org.mockito.Mockito.when(repo.listar(org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(mov(1, 1_000, "gasto", "Otros", null), mov(2, 1_000, "reembolso", "Devoluciones", 1L),
                        mov(3, 1_000, "traspaso", "Traspaso propio", null), mov(4, 1_000, "pago_tarjeta", "Pago de tarjeta", null)));
        var s = new AnalisisService(repo, "America/Santiago");
        var mes = YearMonth.of(2026, 11);
        assertEquals(List.of(1L), s.transacciones(1, mes, false, false).stream().map(Transaccion::id).toList());
        assertEquals(List.of(1L, 4L), s.transacciones(1, mes, true, false).stream().map(Transaccion::id).toList());
        assertEquals(4, s.transacciones(1, mes, true, true).size());
    }
}
