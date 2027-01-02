package cl.gastos.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** DTOs de la API (records inmutables). */
public final class Modelos {
    private Modelos() {}

    /**
     * origen: "notificacion", "gmail", "comprobante" o "manual".
     * tipo: "gasto", "ingreso", "pago_tarjeta", "traspaso" (entre cuentas propias) o "reembolso" (devolución de una compra).
     * reembolsado: cuánto te devolvieron de esta compra. reembolsoDe: la compra que devuelve este reembolso.
     * posibleDuplicadoDe: movimiento con el que se parece (la app pregunta). avisosUnidos: avisos que eran esta misma compra.
     * tipoOriginal: el tipo con que llegó, si lo cambiaste a mano.
     */
    public record Transaccion(long id, OffsetDateTime fecha, BigDecimal monto, String moneda,
                              String comercio, String categoria, String tarjeta, String tipo, String origen,
                              BigDecimal reembolsado, Long reembolsoDe, Long posibleDuplicadoDe, int avisosUnidos, String tipoOriginal) {
        public Transaccion(long id, OffsetDateTime fecha, BigDecimal monto, String moneda,
                           String comercio, String categoria, String tarjeta, String tipo) {
            this(id, fecha, monto, moneda, comercio, categoria, tarjeta, tipo, null, null, null, null, 0, null);
        }

        public Transaccion conMonto(BigDecimal nuevo) {
            return new Transaccion(id, fecha, nuevo, moneda, comercio, categoria, tarjeta, tipo, origen,
                    reembolsado, reembolsoDe, posibleDuplicadoDe, avisosUnidos, tipoOriginal);
        }

        public boolean esIngreso() { return "ingreso".equals(tipo); }
        /** Solo los gastos suman al gasto del mes: el pago de la tarjeta de crédito no (sus compras ya se contaron). */
        public boolean esGasto() { return "gasto".equals(tipo); }
        public boolean esPagoTarjeta() { return "pago_tarjeta".equals(tipo); }
        public boolean esTraspaso() { return "traspaso".equals(tipo); }
        public boolean esReembolso() { return "reembolso".equals(tipo); }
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

    public record CambioTipo(String tipo) {}

    /** Respuesta a "¿Es la misma compra?". */
    public record RespuestaDuplicado(Boolean misma) {}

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

    /** Lo que manda la app al entrar o vincular: el comprobante de identidad (ID token) que le dio Google. */
    public record EntradaGoogle(String idToken) {}

    /** Claves recién creadas: se entregan una sola vez; en la base queda solo su hash. */
    public record Sesion(int usuarioId, String nombre, String apiKey, String tokenNotificaciones, String tokenChat) {}

    /** Persona con cuenta en Lukas (solo las ve el dueño). vinculada = ya entró con Google. */
    public record Persona(int id, String nombre, String correo, boolean vinculada, boolean conAcceso) {}

    public record NuevaPersona(String nombre, String correo) {}

    public record CambioCorreo(String correo) {}

    /** Última versión publicada de la app (para que se actualice sola). */
    public record VersionApp(int versionCode, String versionName, String url, String sha256, String notas) {}
}
