package cl.gastos.app.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import cl.gastos.app.data.*
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.atan2
import kotlin.math.hypot

@Composable
fun PantallaGraficos(estado: EstadoUi) {
    val r = estado.resumen ?: return
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Box(Modifier.entradaEscalonada(0)) { TarjetaDona(r.porCategoria.orEmpty(), r.total) } }
        item { Box(Modifier.entradaEscalonada(1)) { TarjetaRitmo(estado.transacciones, estado.mes, r) } }
        // "Dónde más gastas" y "Quién te transfirió" estaban en Inicio: son análisis, viven aquí (Inicio queda más simple)
        if (!r.topComercios.isNullOrEmpty()) item {
            Box(Modifier.entradaEscalonada(2)) {
                TarjetaRanking("Dónde más gastas", "Comercios y personas con más gasto este mes", r.topComercios, colorSerie(0), "")
            }
        }
        item { Box(Modifier.entradaEscalonada(3)) { TarjetaDiaria(estado.transacciones, estado.mes) } }
        item { Box(Modifier.entradaEscalonada(4)) { TarjetaGastosVsIngresos(desdePrimerMesConDatos(estado.historial)) } }
        if (!r.ingresosPorRemitente.isNullOrEmpty()) item {
            Box(Modifier.entradaEscalonada(5)) {
                TarjetaRanking("Quién te transfirió", "Plata que recibiste este mes", r.ingresosPorRemitente, colorIngreso, "+")
            }
        }
    }
}

// Pie de los gráficos: el valor tocado, o una pista
@Composable
private fun Lectura(texto: String?) {
    androidx.compose.animation.AnimatedContent(targetState = texto, label = "lectura",
        transitionSpec = { androidx.compose.animation.fadeIn(tween(200)).togetherWith(androidx.compose.animation.fadeOut(tween(120))) }) { texto ->
    Text(
        texto ?: "Toca el gráfico para ver los montos",
        style = MaterialTheme.typography.bodyMedium,
        color = if (texto == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        fontWeight = if (texto == null) FontWeight.Normal else FontWeight.SemiBold,
        modifier = Modifier.padding(top = 8.dp),
    )
    }
}

@Composable
private fun PuntoLeyenda(color: Color, texto: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(texto, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------------------------------------------------------- dona por categoría

private data class Segmento(val nombre: String, val total: Double, val color: Color)

@Composable
private fun TarjetaDona(categorias: List<GastoCategoria>, total: Double) {
    Tarjeta {
        Text("Gasto por categoría", style = MaterialTheme.typography.titleMedium)
        if (total <= 0) {
            Text("Aún no hay compras este mes.", color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp))
            return@Tarjeta
        }
        // 5 categorías principales + "Resto" (nunca se inventan colores para más series)
        val principales = categorias.sortedByDescending { it.total }.take(5)
        val resto = total - principales.sumOf { it.total }
        val segmentos = principales.map { Segmento(it.categoria, it.total, colorCategoria(it.categoria)) } +
            (if (resto > 0.5) listOf(Segmento("Resto", resto, colorResto)) else emptyList())
        var sel by remember(categorias) { mutableStateOf<Int?>(null) }
        val giro = rememberProgresoEntrada(categorias, 1100)
        val superficie = MaterialTheme.colorScheme.surface
        val separacion = with(LocalDensity.current) { 2.dp.toPx() }

        Box(Modifier.fillMaxWidth().height(220.dp).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
            Canvas(
                Modifier.size(196.dp)
                    .semantics { contentDescription = "Gasto por categoría: " + segmentos.joinToString(", ") { "${it.nombre} ${porcentaje(it.total, total)}" } }
                    .pointerInput(segmentos) {
                    detectTapGestures { p ->
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val d = hypot(p.x - c.x, p.y - c.y)
                        val radio = minOf(size.width, size.height) / 2f
                        if (d < radio * 0.55f || d > radio) { sel = null; return@detectTapGestures }
                        var ang = Math.toDegrees(atan2((p.y - c.y).toDouble(), (p.x - c.x).toDouble())) + 90
                        if (ang < 0) ang += 360
                        var acum = 0.0
                        sel = segmentos.indexOfFirst { s -> acum += s.total / total * 360; ang <= acum }.takeIf { it >= 0 }
                    }
                },
            ) {
                val grosor = size.minDimension * 0.2f
                val area = Size(size.width - grosor, size.height - grosor)
                val tl = Offset(grosor / 2, grosor / 2)
                var inicio = -90f
                segmentos.forEachIndexed { i, s ->
                    val barrido = (s.total / total * 360).toFloat() * giro
                    drawArc(
                        color = if (sel == null || sel == i) s.color else s.color.copy(alpha = 0.35f),
                        startAngle = inicio, sweepAngle = barrido, useCenter = false,
                        topLeft = tl, size = area, style = Stroke(width = if (sel == i) grosor * 1.12f else grosor),
                    )
                    // separador de 2px del color de la superficie entre segmentos
                    if (segmentos.size > 1) drawArc(superficie, inicio + barrido - 0.6f, 1.2f, false, tl, area,
                        style = Stroke(width = grosor * 1.2f + separacion))
                    inicio += barrido
                }
            }
            Column(Modifier.width(108.dp), horizontalAlignment = Alignment.CenterHorizontally) {   // el hueco de la dona
                val s = sel?.let { segmentos[it] }
                Text(s?.nombre ?: "Total", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(clp(s?.total ?: total), style = MaterialTheme.typography.titleLarge, maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 22.sp))
                if (s != null) Text(porcentaje(s.total, total), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Leyenda + tabla (la identidad nunca depende solo del color)
        val angosta = faltaAncho()
        segmentos.forEachIndexed { i, s ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { sel = if (sel == i) null else i }
                    .background(if (sel == i) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                    .heightIn(min = 44.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(s.color))
                Spacer(Modifier.width(10.dp))
                // Con poco ancho el monto y el porcentaje bajan bajo el nombre, para no cortarlo
                Column(Modifier.weight(1f).padding(end = Espacio.s)) {
                    Text(s.nombre, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (angosta) Text("${clp(s.total)} · ${porcentaje(s.total, total)}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!angosta) Text(porcentaje(s.total, total), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.widthIn(min = 40.dp).padding(end = Espacio.s))
                if (!angosta) Text(clp(s.total), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ---------------------------------------------------------------- gastos vs ingresos (6 meses)

/** Quita los meses vacíos del principio (antes de empezar a usar la app); deja al menos el último. */
fun desdePrimerMesConDatos(h: List<HistorialMes>): List<HistorialMes> {
    val i = h.indexOfFirst { it.gastos > 0 || it.ingresos > 0 }
    return if (i < 0) h.takeLast(1) else h.drop(i)
}

@Composable
private fun TarjetaGastosVsIngresos(historial: List<HistorialMes>) {
    // Barras horizontales: se leen bien aunque haya un solo mes (antes era un par de barras gigantes en el medio)
    val cGasto = colorSerie(0)
    val cIngreso = colorIngreso
    Tarjeta {
        Text("Lo que entró y lo que salió", style = MaterialTheme.typography.titleMedium)
        Text(if (historial.size >= 6) "Últimos 6 meses" else if (historial.size == 1) "Este mes" else "Últimos ${historial.size} meses",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (historial.isEmpty() || historial.all { it.gastos == 0.0 && it.ingresos == 0.0 }) {
            Text("Sin datos todavía.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
            return@Tarjeta
        }
        Row(Modifier.padding(top = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PuntoLeyenda(cIngreso, "Recibido")
            PuntoLeyenda(cGasto, "Gastado")
        }
        val crece = rememberProgresoEntrada(historial)
        val maximo = historial.maxOf { maxOf(it.gastos, it.ingresos) }.coerceAtLeast(1.0)
        val pista = MaterialTheme.colorScheme.surfaceVariant
        historial.reversed().forEach { h ->
            Text(nombreMes(YearMonth.parse(h.mes)), style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
            BarraHorizontal("+" + clp(h.ingresos), (h.ingresos / maximo).toFloat() * crece, cIngreso, pista)
            Spacer(Modifier.height(4.dp))
            BarraHorizontal(clp(h.gastos), (h.gastos / maximo).toFloat() * crece, cGasto, pista)
        }
        Text("Esto compara meses. Cuánto tienes hoy está en el \"Saldo estimado\" de Inicio.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 12.dp))
    }
}

/** Ranking con barras horizontales (la más larga es la de mayor monto). Máximo 5 filas. */
@Composable
private fun TarjetaRanking(titulo: String, subtitulo: String, filas: List<GastoComercio>, color: Color, signo: String) {
    Tarjeta {
        Text(titulo, style = MaterialTheme.typography.titleMedium)
        Text(subtitulo, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val top = filas.take(5)
        val maximo = top.maxOf { it.total }.coerceAtLeast(1.0)
        val crece = rememberProgresoEntrada(top)
        val pista = MaterialTheme.colorScheme.surfaceVariant
        top.forEach { f ->
            Row(Modifier.padding(top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(f.comercio, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${f.cantidad} ${if (f.cantidad == 1) "vez" else "veces"}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            BarraHorizontal(signo + clp(f.total), (f.total / maximo).toFloat() * crece, color, pista)
        }
    }
}

@Composable
private fun BarraHorizontal(etiqueta: String, fraccion: Float, color: Color, pista: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(7.dp)).background(pista)) {
            Box(Modifier.fillMaxWidth(fraccion.coerceIn(0.01f, 1f)).fillMaxHeight().clip(RoundedCornerShape(7.dp)).background(color))
        }
        Text(etiqueta, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1,
            modifier = Modifier.widthIn(min = 96.dp).padding(start = Espacio.s))
    }
}

// ---------------------------------------------------------------- ritmo del mes (gasto acumulado)

/**
 * Cuánto llevas gastado día a día (línea que sube), hacia dónde vas a fin de mes (línea punteada) y tu presupuesto
 * total si tienes presupuestos. Responde "¿voy bien o me voy a pasar?" de un vistazo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TarjetaRitmo(transacciones: List<Transaccion>, mes: YearMonth, r: ResumenMes) {
    val zona = ZoneId.systemDefault()
    val dias = mes.lengthOfMonth()
    val esActual = mes == YearMonth.now(zona)
    val hoy = if (esActual) java.time.LocalDate.now(zona).dayOfMonth else dias
    val acumulado = remember(transacciones, mes) {
        val porDia = DoubleArray(dias)
        transacciones.filter { it.esGasto && it.moneda == "CLP" }.forEach { t ->
            runCatching { OffsetDateTime.parse(t.fecha).atZoneSameInstant(zona).dayOfMonth }.getOrNull()
                ?.let { d -> if (d in 1..dias) porDia[d - 1] += t.gastoNeto }
        }
        var suma = 0.0
        DoubleArray(dias) { i -> suma += porDia[i]; suma }
    }
    val cColor = colorSerie(0)
    val tinta = MaterialTheme.colorScheme.onSurfaceVariant
    Tarjeta {
        Text("Ritmo del mes", style = MaterialTheme.typography.titleMedium)
        Text("Gasto acumulado día a día", style = MaterialTheme.typography.bodySmall, color = tinta)
        val llevas = acumulado[hoy - 1]
        if (llevas <= 0) {
            Text("Aún no hay compras este mes.", color = tinta, modifier = Modifier.padding(vertical = 24.dp))
            return@Tarjeta
        }
        val proyeccion = if (esActual && hoy < dias) maxOf(r.proyeccionCierre, llevas) else llevas
        val presupuesto = r.porCategoria.orEmpty().mapNotNull { it.presupuesto }.sum().takeIf { it > 0 }
        val maximo = maxOf(proyeccion, presupuesto ?: 0.0) * 1.08
        var sel by remember(transacciones) { mutableStateOf<Int?>(null) }
        val crece = rememberProgresoEntrada(transacciones, 1300)
        val rejilla = MaterialTheme.colorScheme.outlineVariant
        val base = MaterialTheme.colorScheme.outline
        val cPresupuesto = colorAviso
        val centro = MaterialTheme.colorScheme.surface

        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PuntoLeyenda(cColor, "Llevas")
            if (proyeccion > llevas) PuntoLeyenda(cColor.copy(alpha = 0.5f), "Proyección")
            if (presupuesto != null) PuntoLeyenda(cPresupuesto, "Presupuesto")
        }
        Text(clp(maximo / 1.08), style = MaterialTheme.typography.labelSmall, color = tinta, modifier = Modifier.padding(top = 10.dp))
        Canvas(
            Modifier.fillMaxWidth().height(170.dp)
                .semantics { contentDescription = "Gasto acumulado: ${clp(llevas)} al día $hoy" +
                    (if (proyeccion > llevas) ", proyección a fin de mes ${clp(proyeccion)}" else "") +
                    (presupuesto?.let { ", presupuesto total ${clp(it)}" } ?: "") }
                .pointerInput(acumulado, hoy) {
                detectTapGestures { p ->
                    val i = (p.x / size.width * dias).toInt().coerceIn(0, hoy - 1)
                    sel = if (sel == i) null else i
                }
            },
        ) {
            dibujarRejilla(rejilla, base)
            fun x(d: Int) = size.width * d / dias                // d = días transcurridos (0..dias)
            fun y(v: Double) = size.height * (1 - (v / maximo).toFloat())
            // Área y línea de lo gastado (se dibujan de izquierda a derecha al entrar)
            val visibles = (hoy * crece).toInt().coerceIn(1, hoy)
            val linea = Path().apply {
                moveTo(0f, size.height)
                for (i in 0 until visibles) lineTo(x(i + 1), y(acumulado[i]))
            }
            val area = Path().apply {
                addPath(linea)
                lineTo(x(visibles), size.height)
                close()
            }
            drawPath(area, Brush.verticalGradient(listOf(cColor.copy(alpha = 0.35f), cColor.copy(alpha = 0.02f))))
            drawPath(linea, cColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val listo = crece >= 0.99f
            // Proyección hasta fin de mes
            if (proyeccion > llevas && listo) {
                drawLine(cColor.copy(alpha = 0.6f), Offset(x(hoy), y(llevas)), Offset(x(dias), y(proyeccion)),
                    strokeWidth = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx())))
            }
            // Presupuesto total del mes
            presupuesto?.let {
                drawLine(cPresupuesto, Offset(0f, y(it)), Offset(size.width, y(it)), strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
            }
            // Punto de hoy (o del día tocado)
            if (listo) {
                val d = sel ?: (hoy - 1)
                val punto = Offset(x(d + 1), y(acumulado[d]))
                drawCircle(cColor, 6.dp.toPx(), punto)
                drawCircle(centro, 2.5.dp.toPx(), punto)
            }
        }
        EjeDias(dias)
        Lectura(sel?.let { "Al día ${it + 1} llevabas ${clp(acumulado[it])}" }
            ?: buildString {
                append(if (esActual) "Llevas ${clp(llevas)} al día $hoy" else "Gastaste ${clp(llevas)} en el mes")
                if (proyeccion > llevas) append(" · a este ritmo cerrarías en ${clp(proyeccion)}")
                presupuesto?.let { p ->
                    append(if (proyeccion > p) " (te pasarías del presupuesto de ${clp(p)})" else " (dentro de tu presupuesto de ${clp(p)})")
                }
            })
    }
}

/** Eje de días: 1, 10, 20 y el último, para ubicarse sin saturar. */
@Composable
private fun EjeDias(dias: Int) {
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 18.dp)) {
        listOf(1, 10, 20, dias).forEach { d ->
            val f = (d - 0.5f) / dias
            Text("$d", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.offset(x = (maxWidth * f - 14.dp).coerceIn(0.dp, maxWidth - 28.dp)).width(28.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

// ---------------------------------------------------------------- gasto por día del mes

@Composable
private fun TarjetaDiaria(transacciones: List<Transaccion>, mes: YearMonth) {
    val zona = ZoneId.systemDefault()
    val dias = mes.lengthOfMonth()
    val porDia = remember(transacciones) {
        val arr = DoubleArray(dias)
        transacciones.filter { it.esGasto && it.moneda == "CLP" }.forEach { t ->
            runCatching { OffsetDateTime.parse(t.fecha).atZoneSameInstant(zona).dayOfMonth }.getOrNull()
                ?.let { d -> if (d in 1..dias) arr[d - 1] += t.gastoNeto }
        }
        arr
    }
    val color = colorSerie(0)
    Tarjeta {
        Text("Gasto por día", style = MaterialTheme.typography.titleMedium)
        Text(nombreMes(mes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val maximo = porDia.maxOrNull() ?: 0.0
        if (maximo <= 0) {
            Text("Aún no hay compras este mes.", color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp))
            return@Tarjeta
        }
        val conGasto = porDia.count { it > 0 }
        val promedio = porDia.sum() / conGasto
        var sel by remember(transacciones) { mutableStateOf<Int?>(null) }
        val crece = rememberProgresoEntrada(transacciones, 1200)
        val rejilla = MaterialTheme.colorScheme.outlineVariant
        val base = MaterialTheme.colorScheme.outline
        val tinta = MaterialTheme.colorScheme.onSurfaceVariant

        Text(clp(maximo), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 12.dp))
        Canvas(
            Modifier.fillMaxWidth().height(140.dp)
                .semantics { contentDescription = "Gasto por día: el día de más gasto fue de ${clp(maximo)}; promedio ${clp(promedio)} en los días con compras" }
                .pointerInput(porDia) {
                detectTapGestures { p ->
                    val i = (p.x / (size.width / dias)).toInt().coerceIn(0, dias - 1)
                    sel = if (sel == i || porDia[i] == 0.0) null else i
                }
            },
        ) {
            dibujarRejilla(rejilla, base)
            val ancho = size.width / dias
            val barra = (ancho - 2.dp.toPx()).coerceAtLeast(2.dp.toPx())
            porDia.forEachIndexed { i, v ->
                // cada día empieza a crecer un poco después que el anterior (efecto ola)
                val avance = ((crece * (dias + 6) - i) / 6f).coerceIn(0f, 1f)
                if (v > 0) barraRedondeada(if (sel == null || sel == i) color else color.copy(alpha = 0.4f),
                    ancho * i + (ancho - barra) / 2, barra, (v / maximo).toFloat() * avance, radio = 3.dp.toPx())
            }
            // línea de promedio (discontinua, recesiva)
            val y = size.height * (1 - (promedio / maximo).toFloat())
            drawLine(tinta, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
        }
        EjeDias(dias)
        Lectura(sel?.let { "Día ${it + 1}: ${clp(porDia[it])}" }
            ?: "Promedio ${clp(promedio)} por día con compras · $conGasto de $dias días")
    }
}

// ---------------------------------------------------------------- utilidades de dibujo

private fun DrawScope.dibujarRejilla(rejilla: Color, base: Color) {
    for (k in 1..3) {
        val y = size.height * k / 4f
        drawLine(rejilla, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
    }
    drawLine(rejilla, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1f)
    drawLine(base, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
}

/** Barra anclada a la base con solo las esquinas superiores redondeadas (4dp). */
private fun DrawScope.barraRedondeada(color: Color, x: Float, ancho: Float, fraccion: Float, radio: Float = 4.dp.toPx()) {
    if (fraccion <= 0f) return
    val alto = (size.height * fraccion).coerceAtLeast(2.dp.toPx())
    val r = minOf(radio, ancho / 2, alto)
    val path = Path().apply {
        addRoundRect(RoundRect(Rect(x, size.height - alto, x + ancho, size.height),
            topLeft = CornerRadius(r), topRight = CornerRadius(r)))
    }
    drawPath(path, color)
}
