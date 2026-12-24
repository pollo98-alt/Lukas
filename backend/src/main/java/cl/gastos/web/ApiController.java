package cl.gastos.web;

import cl.gastos.config.ApiKeyFilter;
import cl.gastos.model.Modelos.*;
import cl.gastos.repo.GastosRepository;
import cl.gastos.service.AnalisisService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
public class ApiController {

    private static final int MAX_NOMBRE_CATEGORIA = 60;
    private static final int MAX_COMERCIO = 80;
    private static final BigDecimal PRESUPUESTO_MAXIMO = BigDecimal.valueOf(1_000_000_000);
    private static final BigDecimal MONTO_MAXIMO = BigDecimal.valueOf(10_000_000_000L);

    private final AnalisisService analisis;
    private final GastosRepository repo;
    private final ZoneId zona;

    public ApiController(AnalisisService analisis, GastosRepository repo, @Value("${app.zona-horaria}") String zona) {
        this.analisis = analisis;
        this.repo = repo;
        this.zona = ZoneId.of(zona);
    }

    /** Público: lo usa n8n cada 10 min para que Render no duerma (y de paso mantiene activo Supabase). */
    @GetMapping("/health")
    public Map<String, String> health() {
        repo.ping();
        return Map.of("status", "ok");
    }

    /** Última versión de la app (204 si no hay ninguna publicada). La app la compara con la instalada. */
    @GetMapping("/api/app/version")
    public org.springframework.http.ResponseEntity<VersionApp> versionApp() {
        return repo.versionApp().map(org.springframework.http.ResponseEntity::ok)
                .orElse(org.springframework.http.ResponseEntity.noContent().build());
    }

    @GetMapping("/api/resumen")
    public ResumenMes resumen(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @RequestParam(required = false) String mes) {
        return analisis.resumen(u, mes(mes));
    }

    @GetMapping("/api/recomendaciones")
    public List<Recomendacion> recomendaciones(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @RequestParam(required = false) String mes) {
        return analisis.recomendaciones(u, mes(mes));
    }

    @GetMapping("/api/transacciones")
    public List<Transaccion> transacciones(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @RequestParam(required = false) String mes,
                                           @RequestParam(defaultValue = "false") boolean pagosTarjeta,
                                           @RequestParam(defaultValue = "false") boolean traspasos) {
        return analisis.transacciones(u, mes(mes), pagosTarjeta, traspasos);
    }

    @GetMapping("/api/historial")
    public List<HistorialMes> historial(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @RequestParam(required = false) String mes,
                                        @RequestParam(defaultValue = "6") int meses) {
        if (meses < 1 || meses > 24) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "meses debe estar entre 1 y 24");
        return analisis.historial(u, mes(mes), meses);
    }

    @GetMapping("/api/categorias")
    public List<Categoria> categorias(@RequestAttribute(ApiKeyFilter.USUARIO) int u) {
        return analisis.categorias(u);
    }

    @PatchMapping("/api/transacciones/{id}/categoria")
    public Map<String, Object> cambiarCategoria(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @PathVariable long id, @RequestBody CambioCategoria body) {
        String categoria = nombreCategoria(body.categoria());
        boolean existe = analisis.categorias(u).stream().anyMatch(c -> c.nombre().equals(categoria));
        if (!existe) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Categoría desconocida");
        if (!repo.actualizarCategoria(u, id, categoria))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Transacción no encontrada");
        // La app aprende: con 2 cambios iguales para el mismo comercio, las compras siguientes llegan bien
        Aprendizaje a = repo.aprenderCategoria(u, id);
        Map<String, Object> r = new HashMap<>();
        r.put("id", id);
        r.put("categoria", categoria);
        r.put("aprendida", a == null ? null : a.aprendida());
        r.put("corregidas", a == null ? 0 : a.corregidas());
        return r;
    }

    /** Corrige el monto de un movimiento (opción "Corregir montos" de Ajustes en la app). */
    @PatchMapping("/api/transacciones/{id}/monto")
    public Map<String, Object> corregirMonto(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @PathVariable long id, @RequestBody CambioMonto body) {
        BigDecimal monto = body == null ? null : body.monto();
        if (monto == null || monto.signum() <= 0 || monto.compareTo(MONTO_MAXIMO) > 0 || monto.scale() > 2)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Monto inválido");
        if (!repo.corregirMonto(u, id, monto))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Transacción no encontrada");
        return Map.of("id", id, "monto", monto);
    }

    /** "¿Es la misma compra?" (posible duplicado): sí = queda una; no = quedan las dos y no se vuelve a preguntar. */
    @PostMapping("/api/transacciones/{id}/duplicado")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resolverDuplicado(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @PathVariable long id, @RequestBody RespuestaDuplicado body) {
        if (body == null || body.misma() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Falta la respuesta");
        if (!repo.resolverDuplicado(u, id, body.misma()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No hay una duda pendiente");
    }

    /** Deshace una unión: vuelve a crear el movimiento del último aviso que se unió a este. */
    @PostMapping("/api/transacciones/{id}/separar")
    public Map<String, Object> separar(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @PathVariable long id) {
        return Map.of("id", repo.separarAviso(u, id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ese movimiento no tiene avisos unidos")));
    }

    /** Marca un traspaso entre cuentas propias o una devolución (o lo devuelve a como estaba). */
    @PatchMapping("/api/transacciones/{id}/tipo")
    public Map<String, Object> cambiarTipo(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @PathVariable long id, @RequestBody CambioTipo body) {
        String tipo = body == null ? null : body.tipo();
        if (tipo == null || !List.of("gasto", "ingreso", "traspaso", "reembolso").contains(tipo))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tipo inválido");
        if (!repo.cambiarTipo(u, id, tipo))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese movimiento no se puede cambiar así");
        return Map.of("id", id, "tipo", tipo);
    }

    /** Agrega un movimiento a mano (efectivo, transferencias que no llegan por notificación). Solo pesos. */
    @PostMapping("/api/transacciones")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> agregarMovimiento(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @RequestBody NuevoMovimiento body) {
        if (body == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Falta el movimiento");
        String tipo = body.tipo();
        if (!"gasto".equals(tipo) && !"ingreso".equals(tipo)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tipo inválido");
        BigDecimal monto = body.monto();
        if (monto == null || monto.signum() <= 0 || monto.compareTo(MONTO_MAXIMO) > 0 || monto.stripTrailingZeros().scale() > 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Monto inválido");
        String comercio = body.comercio() == null ? "" : body.comercio().strip();
        if (comercio.isEmpty() || comercio.length() > MAX_COMERCIO || comercio.chars().anyMatch(Character::isISOControl))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Descripción inválida");
        String categoria;
        if ("ingreso".equals(tipo)) {
            categoria = "Ingresos";
        } else {
            String c = nombreCategoria(body.categoria());
            if ("Ingresos".equals(c) || analisis.categorias(u).stream().noneMatch(x -> x.nombre().equals(c)))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Categoría desconocida");
            categoria = c;
        }
        java.time.OffsetDateTime ahora = java.time.OffsetDateTime.now(zona);
        java.time.OffsetDateTime fecha = body.fecha() == null ? ahora : body.fecha();
        if (fecha.isAfter(ahora.plusMinutes(5)) || fecha.isBefore(ahora.minusYears(1)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Fecha fuera de rango");
        BigDecimal pesos = monto.setScale(0, java.math.RoundingMode.UNNECESSARY);
        long id = repo.agregarManual(u, tipo, pesos, comercio, categoria, fecha)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Ese movimiento ya estaba registrado"));
        return Map.of("id", id);
    }

    /** Borra un movimiento del usuario (agregado a mano o llegado del banco: compra anulada, mal leída, repetida...). */
    @DeleteMapping("/api/transacciones/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void borrarMovimiento(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @PathVariable long id) {
        if (!repo.borrar(u, id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Movimiento no encontrado");
    }

    /** Tu dinero real: el monto que indicaste + ingresos − gastos registrados desde entonces. */
    @GetMapping("/api/saldo")
    public Saldo saldo(@RequestAttribute(ApiKeyFilter.USUARIO) int u) {
        return repo.saldoBase(u).map(b -> {
            BigDecimal base = (BigDecimal) b[0];
            java.time.OffsetDateTime desde = (java.time.OffsetDateTime) b[1];
            BigDecimal[] mov = repo.movimientosDesde(u, desde);
            return new Saldo(true, base, desde, mov[0], mov[1], base.add(mov[0]).subtract(mov[1]));
        }).orElse(new Saldo(false, null, null, BigDecimal.ZERO, BigDecimal.ZERO, null));
    }

    /** Ajusta el saldo al monto real de la cuenta (desde ahora). */
    @PutMapping("/api/saldo")
    public Saldo fijarSaldo(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @RequestBody CambioSaldo body) {
        BigDecimal monto = body == null ? null : body.monto();
        if (monto == null || monto.abs().compareTo(MONTO_MAXIMO) > 0 || monto.scale() > 2)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Monto inválido");
        repo.fijarSaldo(u, monto);
        return saldo(u);
    }

    @PutMapping("/api/categorias/{nombre}/presupuesto")
    public Map<String, Object> cambiarPresupuesto(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @PathVariable("nombre") String nombreRuta,
                                                  @RequestBody CambioPresupuesto body) {
        String nombre = nombreCategoria(nombreRuta);
        var monto = body.presupuestoMensual();
        if (monto != null && (monto.signum() < 0 || monto.compareTo(PRESUPUESTO_MAXIMO) > 0))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Presupuesto fuera de rango");
        if (List.of("Ingresos", "Pago de tarjeta", "Traspaso propio", "Devoluciones").contains(nombre))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Esta categoría no lleva presupuesto");
        if (!repo.actualizarPresupuesto(u, nombre, monto))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Categoría no encontrada");
        Map<String, Object> r = new HashMap<>();
        r.put("categoria", nombre);
        r.put("presupuestoMensual", monto);
        return r;
    }

    /** Nombre de categoría: texto corto (las categorías válidas se comprueban contra la base de datos). */
    private static String nombreCategoria(String nombre) {
        if (nombre == null || nombre.isBlank() || nombre.length() > MAX_NOMBRE_CATEGORIA)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Categoría desconocida");
        return nombre;
    }

    private YearMonth mes(String mes) {
        if (mes == null || mes.isBlank()) return YearMonth.now(zona);
        if (mes.length() != 7) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Formato de mes: AAAA-MM");
        try {
            return YearMonth.parse(mes);
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Formato de mes: AAAA-MM");
        }
    }
}
