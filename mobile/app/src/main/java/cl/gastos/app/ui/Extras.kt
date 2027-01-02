package cl.gastos.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cl.gastos.app.data.Categoria
import cl.gastos.app.data.CobroFijo
import cl.gastos.app.data.Meta
import cl.gastos.app.data.Transaccion
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Solo dígitos, máximo 10 (hasta $9.999.999.999). */
private fun soloDigitos(s: String) = s.filter { it.isDigit() }.take(10)

// ---------------------------------------------------------------- agregar movimiento a mano

/**
 * Agregar un gasto o ingreso que no llegó por notificación (efectivo, transferencias de otro banco…).
 * fecha: hoy, ayer u otra (no futura, máximo un año atrás).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DialogoMovimiento(
    categorias: List<Categoria>,
    onCerrar: () -> Unit,
    onGuardar: (tipo: String, monto: Long, descripcion: String, categoria: String?, fecha: OffsetDateTime?) -> Unit,
) {
    var tipo by remember { mutableStateOf("gasto") }
    var monto by remember { mutableStateOf("") }
    var descripcion by remember { mutableStateOf("") }
    var categoria by remember { mutableStateOf("Otros") }
    var dia by remember { mutableStateOf(LocalDate.now()) }
    var eligiendoFecha by remember { mutableStateOf(false) }
    val valor = monto.toLongOrNull() ?: 0
    val listo = valor > 0 && descripcion.isNotBlank()

    if (eligiendoFecha) {
        val hoyUtc = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val estado = rememberDatePickerState(
            initialSelectedDateMillis = dia.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    utcTimeMillis <= hoyUtc && utcTimeMillis >= hoyUtc - 365L * 24 * 3600 * 1000
            },
        )
        DatePickerDialog(
            onDismissRequest = { eligiendoFecha = false },
            confirmButton = {
                TextButton(onClick = {
                    estado.selectedDateMillis?.let { dia = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    eligiendoFecha = false
                }) { Text("Listo") }
            },
            dismissButton = { TextButton(onClick = { eligiendoFecha = false }) { Text("Cancelar") } },
        ) { DatePicker(estado) }
    }

    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Agregar movimiento") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("gasto" to "💸 Gasto", "ingreso" to "💰 Ingreso").forEachIndexed { i, (t, etiqueta) ->
                        SegmentedButton(selected = tipo == t, onClick = { tipo = t },
                            shape = SegmentedButtonDefaults.itemShape(i, 2), label = { Text(etiqueta) })
                    }
                }
                OutlinedTextField(
                    value = monto, onValueChange = { monto = soloDigitos(it) }, singleLine = true,
                    label = { Text("Monto") }, prefix = { Text("$") },
                    supportingText = { if (valor > 0) Text(clpReal(valor.toDouble())) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = descripcion, onValueChange = { descripcion = it.take(80) }, singleLine = true,
                    label = { Text(if (tipo == "ingreso") "¿De quién o de qué?" else "¿En qué?") },
                    placeholder = { Text(if (tipo == "ingreso") "Ej: venta, mamá, sueldo" else "Ej: feria, almuerzo, peluquería") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (tipo == "gasto") {
                    Text("Categoría", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        categorias.filter { it.nombre != "Ingresos" }.forEach { c ->
                            FilterChip(selected = categoria == c.nombre, onClick = { categoria = c.nombre },
                                label = { Text("${emojiCategoria(c.nombre)} ${c.nombre}", fontSize = 12.sp) })
                        }
                    }
                }
                Text("Fecha", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val hoy = LocalDate.now()
                    FilterChip(selected = dia == hoy, onClick = { dia = hoy }, label = { Text("Hoy") })
                    FilterChip(selected = dia == hoy.minusDays(1), onClick = { dia = hoy.minusDays(1) }, label = { Text("Ayer") })
                    FilterChip(selected = dia.isBefore(hoy.minusDays(1)), onClick = { eligiendoFecha = true },
                        label = { Text(if (dia.isBefore(hoy.minusDays(1))) dia.format(DateTimeFormatter.ofPattern("d MMM", esCL)) else "Otra…") })
                }
            }
        },
        confirmButton = {
            Button(enabled = listo, onClick = {
                // Hoy: la hora actual. Otro día: al mediodía (para que no caiga en el día anterior por la zona horaria)
                val fecha = if (dia == LocalDate.now()) null
                else dia.atTime(LocalTime.NOON).atZone(ZoneId.systemDefault()).toOffsetDateTime()
                onGuardar(tipo, valor, descripcion, if (tipo == "gasto") categoria else null, fecha)
            }) { Text("Agregar") }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } },
    )
}

// ---------------------------------------------------------------- metas de ahorro

@Composable
fun SeccionMetas(metas: List<Meta>, nueva: () -> Unit, aportar: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Seccion("Metas de ahorro", accion = if (metas.size < cl.gastos.app.data.Metas.MAXIMO) {
            { TextButton(onClick = nueva) { Text("+ Nueva meta") } }
        } else null)
        if (metas.isEmpty()) {
            Tarjeta {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BurbujaEmoji("🎯", MaterialTheme.colorScheme.primary, 44)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("¿Para qué quieres ahorrar?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("Crea una meta (vacaciones, un celular, un fondo de emergencia) y ve cómo avanza.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        metas.forEachIndexed { i, m -> TarjetaMeta(m, i) { aportar(m) } }
    }
}

@Composable
private fun TarjetaMeta(m: Meta, indice: Int, aportar: () -> Unit) {
    val (fuente, rebote) = rememberRebote()
    val entrada = rememberProgresoEscalonado(m.id, indice)
    val avance by animateFloatAsState(m.progreso, tween(700, easing = Suave), label = "meta")
    val lograda = m.falta == 0L
    val color = if (lograda) colorIngreso else MaterialTheme.colorScheme.primary
    Card(onClick = aportar, interactionSource = fuente, shape = Forma.tarjeta,
        colors = coloresTarjeta(),
        modifier = Modifier.fillMaxWidth().then(rebote).profundidad()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (lograda) "🏆" else "🎯", fontSize = 22.sp)
                Spacer(Modifier.width(10.dp))
                Text(m.nombre, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${Math.round(m.progreso * 100)}%", fontWeight = FontWeight.Bold, color = color)
            }
            Spacer(Modifier.height(8.dp))
            BarraAvance(avance * entrada, color, 10.dp)
            Spacer(Modifier.height(6.dp))
            Text(
                if (lograda) "¡Lo lograste! Juntaste ${clp(m.ahorrado.toDouble())}."
                else "${clp(m.ahorrado.toDouble())} de ${clp(m.objetivo.toDouble())}" +
                    (m.porMes()?.let { " · aparta ${clp(it.toDouble())} al mes" } ?: " · faltan ${clp(m.falta.toDouble())}"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DialogoNuevaMeta(onCerrar: () -> Unit, onGuardar: (nombre: String, objetivo: Long, fecha: LocalDate?) -> Unit) {
    var nombre by remember { mutableStateOf("") }
    var objetivo by remember { mutableStateOf("") }
    var meses by remember { mutableStateOf<Int?>(6) }
    val valor = objetivo.toLongOrNull() ?: 0
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Nueva meta de ahorro") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(nombre, { nombre = it.take(40) }, singleLine = true, label = { Text("¿Para qué?") },
                    placeholder = { Text("Ej: vacaciones, celular nuevo") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(objetivo, { objetivo = soloDigitos(it) }, singleLine = true, label = { Text("¿Cuánto quieres juntar?") },
                    prefix = { Text("$") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth())
                Text("¿Para cuándo?", style = MaterialTheme.typography.labelLarge)
                // FlowRow: en pantallas angostas "Sin fecha" pasa a la línea siguiente (antes quedaba cortado)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(3, 6, 12).forEach { n ->
                        FilterChip(selected = meses == n, onClick = { meses = n }, label = { Text("$n meses") })
                    }
                    FilterChip(selected = meses == null, onClick = { meses = null }, label = { Text("Sin fecha") })
                }
                meses?.let { n ->
                    if (valor > 0) Text("Tendrías que apartar ${clpReal(((valor + n - 1) / n).toDouble())} al mes.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Button(enabled = nombre.isNotBlank() && valor > 0, onClick = {
                onGuardar(nombre, valor, meses?.let { YearMonth.now().plusMonths(it.toLong() - 1).atEndOfMonth() })
            }) { Text("Crear meta") }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } },
    )
}

@Composable
fun DialogoAportar(m: Meta, onCerrar: () -> Unit, onAportar: (Long) -> Unit, onBorrar: () -> Unit) {
    var monto by remember { mutableStateOf("") }
    var confirmarBorrar by remember { mutableStateOf(false) }
    val valor = monto.toLongOrNull() ?: 0
    if (confirmarBorrar) {
        AlertDialog(
            onDismissRequest = { confirmarBorrar = false },
            title = { Text("¿Borrar la meta \"${m.nombre}\"?") },
            text = { Text("Se borra solo la meta en la app; tu plata no se mueve.") },
            confirmButton = { TextButton(onClick = onBorrar) { Text("Borrar", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmarBorrar = false }) { Text("Cancelar") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(m.nombre) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Llevas ${clp(m.ahorrado.toDouble())} de ${clp(m.objetivo.toDouble())}.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(monto, { monto = soloDigitos(it) }, singleLine = true, label = { Text("Monto") },
                    prefix = { Text("$") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = valor > 0, onClick = { onAportar(valor) }) { Text("Aportar") }
                    OutlinedButton(enabled = valor > 0 && m.ahorrado > 0, onClick = { onAportar(-valor) }) { Text("Sacar") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onCerrar) { Text("Cerrar") } },
        dismissButton = { TextButton(onClick = { confirmarBorrar = true }) { Text("Borrar meta", color = MaterialTheme.colorScheme.error) } },
    )
}

// ---------------------------------------------------------------- cobros fijos

@Composable
fun SeccionCobros(cobros: List<CobroFijo>) {
    // Primero los que aún no se cobran este mes (lo que viene); 3 a la vista y el resto con "Ver todos"
    var todos by remember { mutableStateOf(false) }
    val ordenados = remember(cobros) { cobros.sortedWith(compareBy<CobroFijo>({ it.pagadoEsteMes }, { it.proximo })) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Seccion("Cobros fijos", accion = if (ordenados.size > 3) {
            { TextButton(onClick = { todos = !todos }) { Text(if (todos) "Ver menos" else "Ver todos (${ordenados.size})") } }
        } else null)
        Tarjeta {
            if (cobros.isEmpty()) {
                Text("Aún no detecto cobros fijos. Las suscripciones conocidas (Netflix, Spotify…) aparecen " +
                    "con el primer cobro y el resto cuando se repite 2 meses. Te aviso 2 días antes de cada uno.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Tarjeta
            }
            val hoy = LocalDate.now()
            (if (todos) ordenados else ordenados.take(3)).forEachIndexed { i, c ->
                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BurbujaEmoji(emojiCategoria(c.categoria), colorCategoria(c.categoria), 36)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.nombre, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val dias = ChronoUnit.DAYS.between(hoy, c.proximo)
                        Text(when {
                            c.pagadoEsteMes -> "Ya se cobró este mes · próximo ${c.proximo.format(DateTimeFormatter.ofPattern("d MMM", esCL))}"
                            dias < 0 -> "Suele cobrarse el día ${c.dia} (aún no llega este mes)"
                            dias == 0L -> "Se cobra hoy"
                            dias == 1L -> "Se cobra mañana"
                            else -> "Se cobra en $dias días (día ${c.dia})"
                        } + if (c.vistoUnaVez) " · estimado" else "", style = MaterialTheme.typography.bodySmall,
                            color = if (!c.pagadoEsteMes && dias in 0..2) colorAviso else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(clp(c.monto), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- exportar a Excel (CSV)

/** CSV con ";" y BOM UTF-8: Excel en español lo abre bien, con tildes y columnas separadas. */
fun csvDeMovimientos(transacciones: List<Transaccion>): String {
    val zona = ZoneId.systemDefault()
    val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    // Un texto que empieza con = + - @ Excel lo ejecuta como fórmula: con un ' adelante lo muestra como texto
    fun campo(s: String?) = "\"" + (s ?: "").replace(Regex("[\\r\\n\\t]+"), " ").trim()
        .let { if (it.isNotEmpty() && it[0] in "=+-@") "'$it" else it }.replace("\"", "\"\"") + "\""
    val filas = transacciones.sortedBy { it.fecha }.map { t ->
        val fecha = runCatching { OffsetDateTime.parse(t.fecha).atZoneSameInstant(zona).format(fmt) }.getOrDefault(t.fecha)
        listOf(campo(fecha), campo(when { t.esIngreso -> "Ingreso"; t.esPagoTarjeta -> "Pago de tarjeta"; t.esTraspaso -> "Traspaso propio"
            t.esReembolso -> "Devolución"; else -> "Gasto" }),
            (if (t.esIngreso || t.esTraspaso || t.esReembolso) "" else "-") + Math.round(t.monto), campo(t.moneda), campo(t.nombreVisible),
            campo(t.categoria), campo(if (t.esManual) "Manual" else "Automático")).joinToString(";")
    }
    return "﻿" + (listOf("Fecha;Tipo;Monto;Moneda;Comercio;Categoría;Origen") + filas).joinToString("\r\n")
}

/** Botón que guarda los movimientos del mes como archivo CSV donde elijas (Descargas, Drive…). */
@Composable
fun BotonExportarCsv(transacciones: List<Transaccion>, mes: YearMonth, avisar: (String) -> Unit) {
    val ctx = LocalContext.current
    val lanzador = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(csvDeMovimientos(transacciones).toByteArray(Charsets.UTF_8)) }
        }.isSuccess
        avisar(if (ok) "Listo: ${transacciones.size} movimientos exportados" else "No se pudo guardar el archivo")
    }
    TextButton(onClick = { lanzador.launch("lukas-$mes.csv") }, enabled = transacciones.isNotEmpty()) {
        Text("Exportar a Excel")
    }
}
