package cl.gastos.service;

import cl.gastos.model.Modelos.*;
import cl.gastos.repo.GastosRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Analiza los movimientos: resumen mensual y recomendaciones de ahorro.
 * Solo se consideran montos en CLP para los totales.
 */
@Service
public class AnalisisService {

    static final BigDecimal UMBRAL_HORMIGA = BigDecimal.valueOf(5_000);
    static final int MIN_COMPRAS_HORMIGA = 8;
    static final int MIN_VISITAS_FRECUENTES = 8;
    static final int MESES_HISTORIAL = 3;
    /** Antes de este día (y sin historial) no se proyecta: con 1 o 2 días de datos, multiplicar inventa millones. */
    static final int DIAS_MINIMOS_PROYECCION = 7;

    private final GastosRepository repo;
    private final ZoneId zona;

    public AnalisisService(GastosRepository repo, @Value("${app.zona-horaria}") String zona) {
        this.repo = repo;
        this.zona = ZoneId.of(zona);
    }

    // ------------------------------------------------------------------ API pública

    /**
     * Movimientos del mes. Los pagos de la tarjeta, los traspasos y las devoluciones solo van si la app los pide:
     * las versiones anteriores sumarían como gasto todo tipo que no conocen.
     */
    public List<Transaccion> transacciones(int usuario, YearMonth mes, boolean pagosTarjeta, boolean traspasos) {
        return repo.listar(usuario, inicio(mes), inicio(mes.plusMonths(1))).stream()
                .filter(t -> pagosTarjeta || !t.esPagoTarjeta())
                .filter(t -> traspasos || !t.esTraspaso() && !t.esReembolso())
                .toList();
    }

    /**
     * Para los totales: cada compra vale lo que pagaste menos lo que te devolvieron. Si te devolvieron todo, la compra
     * no cuenta. (En el historial se sigue viendo el monto original.)
     */
    static List<Transaccion> netear(List<Transaccion> l) {
        Map<Long, BigDecimal> devuelto = new HashMap<>();
        for (Transaccion t : l) {
            if (t.reembolsado() != null) devuelto.put(t.id(), t.reembolsado());
        }
        for (Transaccion t : l) {
            // La lista puede no traer "reembolsado": se calcula con las devoluciones que sí están
            if (t.esReembolso() && t.reembolsoDe() != null && l.stream().noneMatch(c -> c.id() == t.reembolsoDe() && c.reembolsado() != null))
                devuelto.merge(t.reembolsoDe(), t.monto(), BigDecimal::add);
        }
        if (devuelto.isEmpty()) return l;
        return l.stream()
                .map(t -> t.esGasto() && devuelto.containsKey(t.id()) ? t.conMonto(t.monto().subtract(devuelto.get(t.id())).max(BigDecimal.ZERO)) : t)
                .filter(t -> !t.esGasto() || t.monto().signum() > 0)
                .toList();
    }

    public ResumenMes resumen(int usuario, YearMonth mes) {
        Datos d = cargar(usuario, mes);
        return calcularResumen(mes, d.historial, d.categorias, LocalDate.now(zona));
    }

    public List<Recomendacion> recomendaciones(int usuario, YearMonth mes) {
        Datos d = cargar(usuario, mes);
        return calcularRecomendaciones(mes, d.historial, d.categorias, LocalDate.now(zona));
    }

    /** Últimos n meses (incluido el indicado), rellenando con 0 los meses sin movimientos. */
    public List<HistorialMes> historial(int usuario, YearMonth hasta, int meses) {
        YearMonth desde = hasta.minusMonths(meses - 1L);
        Map<String, HistorialMes> datos = repo.historial(usuario, inicio(desde)).stream()
                .collect(Collectors.toMap(HistorialMes::mes, h -> h));
        List<HistorialMes> res = new ArrayList<>();
        for (YearMonth m = desde; !m.isAfter(hasta); m = m.plusMonths(1)) {
            res.add(datos.getOrDefault(m.toString(), new HistorialMes(m.toString(), BigDecimal.ZERO, BigDecimal.ZERO)));
        }
        return res;
    }

    public List<Categoria> categorias(int usuario) {
        return repo.categorias(usuario);
    }

    // ------------------------------------------------------------------ lógica pura (testeable)

    ResumenMes calcularResumen(YearMonth mes, List<Transaccion> historial, List<Categoria> cats, LocalDate hoy) {
        List<Transaccion> actual = delMes(historial, mes);
        List<Transaccion> anterior = delMes(historial, mes.minusMonths(1));
        BigDecimal total = suma(actual);
        BigDecimal totalAnt = suma(anterior);
        Map<String, Categoria> catMap = mapaCategorias(cats);

        Map<String, List<Transaccion>> porCat = agrupar(actual, Transaccion::categoria);
        Map<String, BigDecimal> antPorCat = totalesPor(anterior, Transaccion::categoria);

        List<GastoCategoria> categorias = porCat.entrySet().stream()
                .map(e -> {
                    BigDecimal t = suma(e.getValue());
                    Categoria c = catMap.get(e.getKey());
                    return new GastoCategoria(e.getKey(), t, e.getValue().size(), pct(t, total),
                            antPorCat.getOrDefault(e.getKey(), BigDecimal.ZERO),
                            c == null ? null : c.presupuestoMensual(),
                            c != null && c.esEsencial(),
                            presupuestoSugerido(historial, mes, e.getKey(), t, hoy));
                })
                .sorted(Comparator.comparing(GastoCategoria::total).reversed())
                .toList();

        // Agrupado por nombre limpio: los 6 "PAYU UBER TRIP ..." son una sola fila "Uber"
        List<GastoComercio> top = agrupar(actual, Transaccion::nombre).values().stream()
                .map(l -> new GastoComercio(l.get(0).nombre(), suma(l), l.size()))
                .sorted(Comparator.comparing(GastoComercio::total).reversed())
                .limit(5)
                .toList();

        // Mes en curso: se compara con los MISMOS días del mes anterior (1 al día de hoy). Antes se comparaba lo
        // gastado a la fecha con el mes anterior completo, y a comienzo de mes siempre parecía "▼ 80%".
        BigDecimal antComparable = YearMonth.from(hoy).equals(mes)
                ? suma(anterior.stream().filter(t -> t.fecha().atZoneSameInstant(zona).getDayOfMonth() <= hoy.getDayOfMonth()).toList())
                : totalAnt;
        Double variacion = antComparable.signum() == 0 ? null
                : total.subtract(antComparable).multiply(BigDecimal.valueOf(100))
                    .divide(antComparable, 1, RoundingMode.HALF_UP).doubleValue();

        List<Transaccion> ingresos = ingresosDelMes(historial, mes);
        BigDecimal totalIngresos = suma(ingresos);
        List<GastoComercio> porRemitente = agrupar(ingresos, t -> t.nombre().toLowerCase(Locale.ROOT)).values().stream()
                .map(l -> new GastoComercio(l.get(0).nombre(), suma(l), l.size()))
                .sorted(Comparator.comparing(GastoComercio::total).reversed())
                .toList();

        return new ResumenMes(mes.toString(), total, totalAnt, variacion, proyectar(historial, mes, total, hoy),
                actual.size(), categorias, top,
                totalIngresos, suma(ingresosDelMes(historial, mes.minusMonths(1))), totalIngresos.subtract(total),
                porRemitente,
                (int) actual.stream().filter(t -> !t.esTransferencia()).count(),
                (int) actual.stream().filter(Transaccion::esTransferencia).count());
    }

    List<Recomendacion> calcularRecomendaciones(YearMonth mes, List<Transaccion> historial,
                                                List<Categoria> cats, LocalDate hoy) {
        List<Recomendacion> recs = new ArrayList<>();
        Map<String, Categoria> catMap = mapaCategorias(cats);
        List<Transaccion> actual = delMes(historial, mes);
        if (actual.isEmpty()) {
            return recs;
        }
        BigDecimal total = suma(actual);
        Map<String, BigDecimal> porCat = totalesPor(actual, Transaccion::categoria);

        // 1. Presupuestos excedidos: grave (rojo) si te pasaste más de un 25%; si son varios, un solo consejo
        record Exceso(String cat, BigDecimal total, BigDecimal presupuesto, BigDecimal exceso) {
            boolean grave() { return exceso.compareTo(presupuesto.multiply(BigDecimal.valueOf(0.25))) > 0; }
        }
        List<Exceso> excesos = new ArrayList<>();
        porCat.forEach((cat, t) -> {
            Categoria c = catMap.get(cat);
            if (c != null && c.presupuestoMensual() != null && t.compareTo(c.presupuestoMensual()) > 0) {
                excesos.add(new Exceso(cat, t, c.presupuestoMensual(), t.subtract(c.presupuestoMensual())));
            }
        });
        excesos.sort(Comparator.comparing(Exceso::exceso).reversed());
        if (excesos.size() == 1) {
            Exceso e = excesos.get(0);
            recs.add(new Recomendacion("PRESUPUESTO", e.grave() ? "alta" : "media",
                    "Te pasaste del presupuesto en " + e.cat(),
                    "Llevas " + clp(e.total()) + " de un presupuesto de " + clp(e.presupuesto())
                            + " (" + clp(e.exceso()) + " de más).", e.exceso()));
        } else if (excesos.size() > 1) {
            String detalle = excesos.stream().map(e -> e.cat() + " (+" + clp(e.exceso()) + ")")
                    .collect(Collectors.joining(", "));
            boolean muyBajo = excesos.stream().anyMatch(e -> e.total().compareTo(e.presupuesto().multiply(BigDecimal.valueOf(2))) > 0);
            recs.add(new Recomendacion("PRESUPUESTO", excesos.stream().anyMatch(Exceso::grave) ? "alta" : "media",
                    "Te pasaste del presupuesto en " + excesos.size() + " categorías",
                    detalle + "." + (muyBajo ? " Si algún presupuesto es demasiado bajo para tu gasto real, "
                            + "revisa el sugerido en Presupuestos." : ""),
                    excesos.stream().map(Exceso::exceso).reduce(BigDecimal.ZERO, BigDecimal::add)));
        }

        // 2. Categorías no esenciales que subieron vs. el promedio de los últimos meses
        porCat.forEach((cat, t) -> {
            if (esEsencial(catMap, cat)) return;
            BigDecimal prom = promedioPrevio(historial, mes, cat);
            if (prom.signum() > 0 && t.compareTo(prom.multiply(BigDecimal.valueOf(1.25))) > 0
                    && t.subtract(prom).compareTo(BigDecimal.valueOf(10_000)) > 0) {
                recs.add(new Recomendacion("AUMENTO", "media",
                        cat + " subió " + Math.round(pct(t.subtract(prom), prom)) + "%",
                        "Este mes llevas " + clp(t) + " en " + cat + ", cuando tu promedio es " + clp(prom)
                                + ". Volver a tu promedio te ahorra " + clp(t.subtract(prom)) + ".",
                        t.subtract(prom)));
            }
        });

        // 3. Gastos hormiga
        List<Transaccion> hormiga = actual.stream()
                .filter(t -> t.monto().compareTo(UMBRAL_HORMIGA) < 0 && !esEsencial(catMap, t.categoria()) && !t.esTransferencia())
                .toList();
        if (hormiga.size() >= MIN_COMPRAS_HORMIGA) {
            BigDecimal s = suma(hormiga);
            recs.add(new Recomendacion("HORMIGA", "media", "Gastos hormiga: " + hormiga.size() + " compras pequeñas",
                    "Compras de menos de " + clp(UMBRAL_HORMIGA) + " suman " + clp(s) + " este mes ("
                            + Math.round(pct(s, total)) + "% del total). Reducirlas a la mitad te ahorra "
                            + clp(mitad(s)) + ".", mitad(s)));
        }

        // 4. Comercios no esenciales muy frecuentes (las transferencias a personas no son "compras")
        agrupar(actual.stream().filter(t -> !t.esTransferencia()).toList(), Transaccion::nombre).values().forEach(l -> {
            if (l.size() >= MIN_VISITAS_FRECUENTES && !esEsencial(catMap, l.get(0).categoria())) {
                BigDecimal s = suma(l);
                BigDecimal ahorro = s.multiply(BigDecimal.valueOf(0.3)).setScale(0, RoundingMode.HALF_UP);
                recs.add(new Recomendacion("FRECUENCIA", "media",
                        "Compraste " + l.size() + " veces en " + l.get(0).nombre(),
                        "Suma " + clp(s) + " este mes. Bajar un 30% la frecuencia te ahorra " + clp(ahorro) + ".",
                        ahorro));
            }
        });

        // 5. Suscripciones / cobros recurrentes
        for (GastoComercio sub : recurrentes(historial, mes, catMap)) {
            recs.add(new Recomendacion("SUSCRIPCION", "baja", "Cobro recurrente: " + sub.comercio(),
                    "Te cobran cerca de " + clp(sub.total()) + " todos los meses. ¿Lo sigues usando?",
                    sub.total()));
        }

        // 6. Una categoría no esencial domina el gasto
        porCat.forEach((cat, t) -> {
            double p = pct(t, total);
            if (!esEsencial(catMap, cat) && !"Otros".equals(cat) && p >= 30 && actual.size() >= 5) {
                BigDecimal ahorro = t.multiply(BigDecimal.valueOf(0.2)).setScale(0, RoundingMode.HALF_UP);
                recs.add(new Recomendacion("CONCENTRACION", "media",
                        cat + " es el " + Math.round(p) + "% de tus gastos",
                        "Es tu mayor gasto no esencial. Recortarlo un 20% significa " + clp(ahorro) + " al mes.",
                        ahorro));
            }
        });

        // 7. Proyección del mes en curso
        if (YearMonth.from(hoy).equals(mes)) {
            BigDecimal proy = proyectar(historial, mes, total, hoy);
            BigDecimal ant = suma(delMes(historial, mes.minusMonths(1)));
            if (ant.signum() > 0 && proy.compareTo(ant.multiply(BigDecimal.valueOf(1.1))) > 0) {
                recs.add(new Recomendacion("PROYECCION", "alta", "Vas a gastar más que el mes pasado",
                        "A este ritmo cerrarás el mes en " + clp(proy) + " (el mes pasado fueron " + clp(ant) + ").",
                        proy.subtract(ant)));
            }
        }

        // 8. Gastaste más de lo que recibiste por transferencias
        BigDecimal ingresos = suma(ingresosDelMes(historial, mes));
        if (ingresos.signum() > 0 && total.compareTo(ingresos) > 0) {
            BigDecimal deficit = total.subtract(ingresos);
            recs.add(new Recomendacion("BALANCE", "alta", "Gastas más de lo que recibes",
                    "Este mes recibiste " + clp(ingresos) + " y gastaste " + clp(total)
                            + ". Te faltan " + clp(deficit) + " para quedar a mano.", deficit));
        }

        Map<String, Integer> orden = Map.of("alta", 0, "media", 1, "baja", 2);
        recs.sort(Comparator.<Recomendacion, Integer>comparing(r -> orden.get(r.nivel()))
                .thenComparing(Recomendacion::ahorroPotencialMensual, Comparator.reverseOrder()));
        return recs;
    }

    /**
     * Cobros tipo suscripción: un único cargo por mes, en al menos 3 de los últimos 4 meses,
     * con montos similares (±15%) y en categorías no esenciales (no avisa por la luz o el agua).
     */
    List<GastoComercio> recurrentes(List<Transaccion> historial, YearMonth mes, Map<String, Categoria> catMap) {
        Map<String, Map<YearMonth, List<BigDecimal>>> porComercio = new HashMap<>();
        Map<String, String> nombres = new HashMap<>();
        for (Transaccion t : historial) {
            if (!"CLP".equalsIgnoreCase(t.moneda()) || !t.esGasto() || t.esTransferencia()
                    || esEsencial(catMap, t.categoria())) continue;
            YearMonth m = YearMonth.from(t.fecha().atZoneSameInstant(zona));
            if (m.isAfter(mes) || m.isBefore(mes.minusMonths(MESES_HISTORIAL))) continue;
            String k = normalizar(t.comercio());
            nombres.putIfAbsent(k, t.nombre());
            porComercio.computeIfAbsent(k, x -> new HashMap<>())
                    .computeIfAbsent(m, x -> new ArrayList<>()).add(t.monto());
        }
        List<GastoComercio> res = new ArrayList<>();
        porComercio.forEach((k, meses) -> {
            if (meses.size() < 3 || !meses.containsKey(mes) && !meses.containsKey(mes.minusMonths(1))) return;
            if (meses.values().stream().anyMatch(l -> l.size() != 1)) return;   // varias compras/mes = no es suscripción
            List<BigDecimal> montos = meses.values().stream().map(l -> l.get(0)).toList();
            BigDecimal min = Collections.min(montos);
            BigDecimal max = Collections.max(montos);
            if (min.signum() > 0 && max.compareTo(min.multiply(BigDecimal.valueOf(1.15))) <= 0) {
                BigDecimal prom = montos.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                        .divide(BigDecimal.valueOf(montos.size()), 0, RoundingMode.HALF_UP);
                res.add(new GastoComercio(nombres.get(k), prom, montos.size()));
            }
        });
        res.sort(Comparator.comparing(GastoComercio::total).reversed());
        return res;
    }

    // ------------------------------------------------------------------ utilidades

    private record Datos(List<Transaccion> historial, List<Categoria> categorias) {}

    private Datos cargar(int usuario, YearMonth mes) {
        var hist = repo.listar(usuario, inicio(mes.minusMonths(MESES_HISTORIAL)), inicio(mes.plusMonths(1)));
        return new Datos(netear(hist), repo.categorias(usuario));
    }

    private OffsetDateTime inicio(YearMonth mes) {
        return mes.atDay(1).atStartOfDay(zona).toOffsetDateTime();
    }

    /** Gastos en CLP del mes (ni los ingresos ni los pagos de la tarjeta entran al análisis de gasto). */
    private List<Transaccion> delMes(List<Transaccion> l, YearMonth mes) {
        return movimientosDelMes(l, mes).stream().filter(Transaccion::esGasto).toList();
    }

    /** Dinero recibido (transferencias, abonos) en CLP del mes. */
    private List<Transaccion> ingresosDelMes(List<Transaccion> l, YearMonth mes) {
        return movimientosDelMes(l, mes).stream().filter(Transaccion::esIngreso).toList();
    }

    private List<Transaccion> movimientosDelMes(List<Transaccion> l, YearMonth mes) {
        return l.stream()
                .filter(t -> "CLP".equalsIgnoreCase(t.moneda()))
                .filter(t -> YearMonth.from(t.fecha().atZoneSameInstant(zona)).equals(mes))
                .toList();
    }

    private BigDecimal promedioPrevio(List<Transaccion> hist, YearMonth mes, String cat) {
        BigDecimal s = BigDecimal.ZERO;
        int meses = 0;
        for (int i = 1; i <= MESES_HISTORIAL; i++) {
            List<Transaccion> m = delMes(hist, mes.minusMonths(i));
            if (m.isEmpty()) continue;              // mes sin datos (aún no se importaba)
            meses++;
            s = s.add(suma(m.stream().filter(t -> cat.equals(t.categoria())).toList()));
        }
        return meses == 0 ? BigDecimal.ZERO : s.divide(BigDecimal.valueOf(meses), 0, RoundingMode.HALF_UP);
    }

    /**
     * Presupuesto sugerido: tu promedio en la categoría de los meses anteriores con datos (o, si no hay, lo que
     * proyectas este mes) + 10% de margen, redondeado hacia arriba a $5.000.
     */
    BigDecimal presupuestoSugerido(List<Transaccion> historial, YearMonth mes, String cat, BigDecimal totalMes, LocalDate hoy) {
        BigDecimal base = promedioPrevio(historial, mes, cat);
        if (base.signum() == 0) {
            boolean muyPronto = YearMonth.from(hoy).equals(mes) && hoy.getDayOfMonth() < DIAS_MINIMOS_PROYECCION;
            base = muyPronto ? totalMes : proyeccion(mes, totalMes, hoy);
        }
        BigDecimal conMargen = base.multiply(BigDecimal.valueOf(1.1));
        BigDecimal paso = BigDecimal.valueOf(5_000);
        BigDecimal r = conMargen.divide(paso, 0, RoundingMode.CEILING).multiply(paso);
        return r.max(paso);
    }

    /**
     * Cuánto habrás gastado al cerrar el mes en curso. Lo que falta del mes se estima con un ritmo diario que
     * mezcla el de este mes con el de los meses anteriores: el día 1 pesa casi solo tu historial y a fin de mes
     * casi solo el mes actual. Las compras grandes y puntuales (más de COMPRA_GRANDE_X veces tu compra típica)
     * cuentan una vez, en lo ya gastado, pero no marcan el ritmo: no se repiten todos los días.
     * Antes era lineal (total × días del mes ÷ hoy): una compra grande el día 1 se multiplicaba por 31.
     */
    BigDecimal proyectar(List<Transaccion> historial, YearMonth mes, BigDecimal total, LocalDate hoy) {
        if (!YearMonth.from(hoy).equals(mes)) return total;
        int dias = mes.lengthOfMonth();
        int hoyDia = hoy.getDayOfMonth();
        LocalDate inicioMes = mes.atDay(1);
        LocalDate desde = mes.minusMonths(MESES_HISTORIAL).atDay(1);
        List<Transaccion> previos = gastosEntre(historial, desde, inicioMes);
        List<Transaccion> esteMes = gastosEntre(historial, inicioMes, hoy.plusDays(1));
        BigDecimal umbral = umbralCompraGrande(previos, esteMes);
        double ritmoActual = sumaHasta(esteMes, umbral).doubleValue() / hoyDia;

        BigDecimal ritmoPrevio = null;
        if (!previos.isEmpty()) {
            LocalDate primero = previos.stream().map(t -> t.fecha().atZoneSameInstant(zona).toLocalDate())
                    .min(Comparator.naturalOrder()).orElseThrow();
            // Desde el primer día con datos: si empezaste a usar la app a mitad de mes, ese mes no es "completo"
            long diasConDatos = java.time.temporal.ChronoUnit.DAYS.between(primero, inicioMes);
            if (diasConDatos >= DIAS_MINIMOS_PROYECCION) {
                ritmoPrevio = sumaHasta(previos, umbral).divide(BigDecimal.valueOf(diasConDatos), 2, RoundingMode.HALF_UP);
            }
        }
        double ritmo;
        if (ritmoPrevio != null) {
            double peso = (double) hoyDia / dias;
            ritmo = peso * ritmoActual + (1 - peso) * ritmoPrevio.doubleValue();
        } else if (hoyDia >= DIAS_MINIMOS_PROYECCION) {
            ritmo = ritmoActual;
        } else {
            return total;   // sin historial y con menos de una semana: no se inventa nada
        }
        return total.add(BigDecimal.valueOf(ritmo * (dias - hoyDia))).setScale(0, RoundingMode.HALF_UP);
    }

    /** Una compra es "grande y puntual" si supera COMPRA_GRANDE_X veces la mediana de tus compras. */
    static final int COMPRA_GRANDE_X = 10;

    private static BigDecimal umbralCompraGrande(List<Transaccion> previos, List<Transaccion> esteMes) {
        List<BigDecimal> montos = new ArrayList<>();
        previos.forEach(t -> montos.add(t.monto()));
        esteMes.forEach(t -> montos.add(t.monto()));
        if (montos.isEmpty()) return null;
        Collections.sort(montos);
        int n = montos.size();
        BigDecimal mediana = n % 2 == 1 ? montos.get(n / 2)
                : montos.get(n / 2 - 1).add(montos.get(n / 2)).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
        return mediana.multiply(BigDecimal.valueOf(COMPRA_GRANDE_X));
    }

    private static BigDecimal sumaHasta(List<Transaccion> l, BigDecimal umbral) {
        return suma(umbral == null ? l : l.stream().filter(t -> t.monto().compareTo(umbral) <= 0).toList());
    }

    /** Gastos en CLP con fecha (hora de Chile) en [desde, hasta). */
    private List<Transaccion> gastosEntre(List<Transaccion> hist, LocalDate desde, LocalDate hasta) {
        return hist.stream()
                .filter(t -> "CLP".equalsIgnoreCase(t.moneda()) && t.esGasto())
                .filter(t -> {
                    LocalDate f = t.fecha().atZoneSameInstant(zona).toLocalDate();
                    return !f.isBefore(desde) && f.isBefore(hasta);
                })
                .toList();
    }

    /** Proyección lineal simple (total × días del mes ÷ día de hoy). */
    static BigDecimal proyeccion(YearMonth mes, BigDecimal total, LocalDate hoy) {
        if (!YearMonth.from(hoy).equals(mes)) return total;
        return total.multiply(BigDecimal.valueOf(mes.lengthOfMonth()))
                .divide(BigDecimal.valueOf(hoy.getDayOfMonth()), 0, RoundingMode.HALF_UP);
    }

    private static Map<String, Categoria> mapaCategorias(List<Categoria> cats) {
        return cats.stream().collect(Collectors.toMap(Categoria::nombre, c -> c));
    }

    private static boolean esEsencial(Map<String, Categoria> m, String cat) {
        Categoria c = m.get(cat);
        return c != null && c.esEsencial();
    }

    private static <K> Map<K, List<Transaccion>> agrupar(List<Transaccion> l,
                                                         java.util.function.Function<Transaccion, K> f) {
        return l.stream().collect(Collectors.groupingBy(f, LinkedHashMap::new, Collectors.toList()));
    }

    private static Map<String, BigDecimal> totalesPor(List<Transaccion> l,
                                                      java.util.function.Function<Transaccion, String> f) {
        return l.stream().collect(Collectors.groupingBy(f, LinkedHashMap::new,
                Collectors.reducing(BigDecimal.ZERO, Transaccion::monto, BigDecimal::add)));
    }

    static BigDecimal suma(List<Transaccion> l) {
        return l.stream().map(Transaccion::monto).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static double pct(BigDecimal parte, BigDecimal total) {
        if (total.signum() == 0) return 0;
        return parte.multiply(BigDecimal.valueOf(100)).divide(total, 1, RoundingMode.HALF_UP).doubleValue();
    }

    private static BigDecimal mitad(BigDecimal v) {
        return v.divide(BigDecimal.valueOf(2), 0, RoundingMode.HALF_UP);
    }

    /** Agrupa variantes del mismo comercio ("UBER *TRIP 123" ~ "UBER *TRIP 456"). */
    static String normalizar(String comercio) {
        return comercio.toLowerCase(Locale.ROOT)
                .replaceAll("[0-9*#]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    static String clp(BigDecimal v) {
        NumberFormat f = NumberFormat.getIntegerInstance(Locale.forLanguageTag("es-CL"));
        return "$" + f.format(v.setScale(0, RoundingMode.HALF_UP));
    }
}
