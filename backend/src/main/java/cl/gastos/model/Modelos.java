package cl.gastos.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** DTOs de la API (records inmutables). */
public final class Modelos {
    private Modelos() {}

    /** origen: "notificacion", "gmail", "comprobante" o "manual" (solo los "manual" se pueden borrar desde la app). */
    public record Transaccion(long id, OffsetDateTime fecha, BigDecimal monto, String moneda,
                              String comercio, String categoria, String tarjeta, String tipo, String origen) {
        public Transaccion(long id, OffsetDateTime fecha, BigDecimal monto, String moneda,
                           String comercio, String categoria, String tarjeta, String tipo) {
            this(id, fecha, monto, moneda, comercio, categoria, tarjeta, tipo, null);
        }

        public boolean esIngreso() { return "ingreso".equals(tipo); }
        /** Solo los gastos suman al gasto del mes: el pago de la tarjeta de crédito no (sus compras ya se contaron). */
        public boolean esGasto() { return "gasto".equals(tipo); }
        public boolean esPagoTarjeta() { return "pago_tarjeta".equals(tipo); }
        public boolean esTransferencia() { return "Transferencias".equals(categoria); }

        /** Nombre limpio para mostrar en la app ("PAYU UBER TRIP SANTIAGO CHL" → "Uber"). */
        @com.fasterxml.jackson.annotation.JsonProperty("nombre")
        public String nombre() { return cl.gastos.service.NombreComercio.mostrar(comercio, tipo, categoria); }
    }

    public record Categoria(String nombre, BigDecimal presupuestoMensual, boolean esEsencial) {}

    /** presupuestoSugerido: según lo que sueles gastar en la categoría (redondeado hacia arriba a $5.000). */
    public record GastoCategoria(String categoria, BigDecimal total, int cantidad, double porcentaje,
                                 BigDecimal totalMesAnterior, BigDecimal presupuesto, boolean esEsencial,
                                 BigDecimal presupuestoSugerido) {}

    public record GastoComercio(String comercio, BigDecimal total, int cantidad) {}

    public record ResumenMes(String mes, BigDecimal total, BigDecimal totalMesAnterior, Double variacionPct,
                             BigDecimal proyeccionCierre, int cantidadTransacciones,
                             List<GastoCategoria> porCategoria, List<GastoComercio> topComercios,
                             BigDecimal totalIngresos, BigDecimal ingresosMesAnterior, BigDecimal balance,
                             List<GastoComercio> ingresosPorRemitente,
                             int cantidadCompras, int cantidadTransferencias) {}

    public record Recomendacion(String tipo, String nivel, String titulo, String mensaje,
                                BigDecimal ahorroPotencialMensual) {}

    /** Totales de un mes para el gráfico de barras (gastos vs. ingresos). */
    public record HistorialMes(String mes, BigDecimal gastos, BigDecimal ingresos) {}

    public record CambioCategoria(String categoria) {}

    public record CambioMonto(BigDecimal monto) {}

    /** Movimiento agregado a mano en la app (efectivo, transferencias que no avisan). fecha null = ahora. */
    public record NuevoMovimiento(String tipo, BigDecimal monto, String comercio, String categoria, OffsetDateTime fecha) {}

    /** Dinero real: el monto que indicaste en "desde", más ingresos y menos gastos registrados después. */
    public record Saldo(boolean configurado, BigDecimal base, OffsetDateTime desde, BigDecimal ingresos,
                        BigDecimal gastos, BigDecimal saldo) {}

    public record CambioSaldo(BigDecimal monto) {}

    /** null = sin presupuesto. */
    public record CambioPresupuesto(java.math.BigDecimal presupuestoMensual) {}

    /** Resultado de aprender de un cambio manual: categoría aprendida (o null) y compras anteriores corregidas. */
    public record Aprendizaje(String aprendida, int corregidas) {}

    /** Última versión publicada de la app (para que se actualice sola). */
    public record VersionApp(int versionCode, String versionName, String url, String sha256, String notas) {}
}
