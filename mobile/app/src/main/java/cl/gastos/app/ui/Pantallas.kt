package cl.gastos.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cl.gastos.app.data.*
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

/** icono: uno de Material, o el dibujo de res/drawable. */
private data class Pestana(val titulo: String, val icono: ImageVector? = null, val dibujo: Int = 0)

private val PESTANAS = listOf(
    Pestana("Inicio", Icons.Filled.Home),
    Pestana("Gráficos", dibujo = cl.gastos.app.R.drawable.ic_graficos),
    Pestana("Asistente", dibujo = cl.gastos.app.R.drawable.ic_chat),
    Pestana("Historial", Icons.AutoMirrored.Filled.List),
    Pestana("Actividad", Icons.Filled.Notifications),
)

fun nombreMes(mes: java.time.YearMonth): String =
    mes.month.getDisplayName(TextStyle.FULL, esCL).replaceFirstChar { it.uppercase() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppGastos(vm: GastosViewModel = viewModel()) {
    TemaGastos {
        val estado by vm.estado.collectAsStateWithLifecycle()
        var tab by rememberSaveable { mutableIntStateOf(0) }
        val conClaves by Credenciales.configurado.collectAsStateWithLifecycle()
        val configurado = conClaves || cl.gastos.app.BuildConfig.DEMO   // la demo no necesita claves
        var editandoConexion by rememberSaveable { mutableStateOf(false) }
        var viendoAjustes by rememberSaveable { mutableStateOf(false) }
        var viendoPersonas by rememberSaveable { mutableStateOf(false) }
        var agregando by rememberSaveable { mutableStateOf(false) }
        val avisos = remember { SnackbarHostState() }
        // ¿Hay una versión nueva de la app? (se revisa al abrir; la demo no se actualiza)
        if (configurado && !cl.gastos.app.BuildConfig.DEMO) AvisoActualizacion()
        // Avisos cortos: movimiento agregado, errores de acciones, archivo exportado…
        LaunchedEffect(estado.mensaje) {
            estado.mensaje?.let { avisos.currentSnackbarData?.dismiss(); avisos.showSnackbar(it); vm.mensajeMostrado() }
        }

        // Alguien entró o salió: se cierra la pantalla de conexión y se parte de cero. Se mira el estado, en vez de esperar
        // un aviso de esa pantalla, porque si se gira el teléfono mientras responde el servidor ese aviso se perdía
        val sesion by Sesion.cambios.collectAsStateWithLifecycle()
        LaunchedEffect(sesion) { if (vm.alCambiarSesion(sesion)) editandoConexion = false }

        // Sin claves (primera vez, o se cerró la sesión) la app solo muestra la pantalla de conexión
        if (!configurado || editandoConexion) {
            // El fondo cubre también la barra de estado (antes se veía blanca); el contenido va debajo de ella
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.systemBarsPadding()) {
                    PantallaConexion(puedeCancelar = configurado) { editandoConexion = false }
                }
            }
            return@TemaGastos
        }
        if (viendoPersonas) {
            androidx.activity.compose.BackHandler { viendoPersonas = false }
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.systemBarsPadding().imePadding()) { PantallaPersonas { viendoPersonas = false } }
            }
            return@TemaGastos
        }
        if (viendoAjustes) {
            androidx.activity.compose.BackHandler { viendoAjustes = false }
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.systemBarsPadding()) {
                    PantallaAjustes(volver = { viendoAjustes = false }, abrirConexion = { editandoConexion = true },
                        abrirPersonas = { viendoPersonas = true })
                }
            }
            return@TemaGastos
        }

        val fondo = MaterialTheme.colorScheme.background
        // En Historial no: los títulos de día quedan fijos con fondo liso y se verían como un parche
        val resplandor = Marca.sombra.copy(alpha = if (tab == 3) 0f else if (isSystemInDarkTheme()) 0.28f else 0.10f)
        Scaffold(
            modifier = Modifier.background(fondo).drawBehind {
                drawRect(Brush.radialGradient(listOf(resplandor, Color.Transparent),
                    center = Offset(size.width / 2f, 0f), radius = size.height * 0.55f))
            },
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,   // sin esto, sobre transparente el texto sale negro
            topBar = { BarraSuperior(tab, estado, vm) { viendoAjustes = true } },
            snackbarHost = { SnackbarHost(avisos) },
            bottomBar = {
                // Mientras se escribe se esconde: el teclado ya ocupa media pantalla
                if (!WindowInsets.isImeVisible) ZonaInferior {
                    BarraNavegacion(PESTANAS.map { it.titulo },
                        PESTANAS.map { it.icono ?: ImageVector.vectorResource(it.dibujo) }, tab) { tab = it }
                }
            },
        ) { pad ->
            // consumeWindowInsets: el espacio de la barra de navegación ya está en "pad"; sin esto, el chat
            // lo sumaba otra vez sobre el teclado y quedaba muy arriba
            // En la demo (capturas y videos) se simula una compra recién registrada para mostrar la animación
            if (cl.gastos.app.BuildConfig.DEMO) LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(2500)
                cl.gastos.app.notificaciones.Avisos.registros.emit(
                    cl.gastos.app.notificaciones.Avisos.Registro("compra", "STARBUCKS COSTANERA · Comida y delivery"))
            }
            Box(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                AvisoErrorAnterior()
                AvisoPermisoNotificaciones()
                if (tab != 4) AvisoPorRevisar { tab = 4 }
                // Transición entre pestañas: se desliza hacia el lado al que te mueves y se desvanece
                androidx.compose.animation.AnimatedContent(
                    targetState = tab,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (androidx.compose.animation.slideInHorizontally(tween(320, easing = Suave)) { it / 5 * dir } +
                            androidx.compose.animation.fadeIn(tween(260)))
                            .togetherWith(
                                androidx.compose.animation.slideOutHorizontally(tween(260, easing = Suave)) { -it / 8 * dir } +
                                    androidx.compose.animation.fadeOut(tween(180))
                            )
                    },
                    label = "pestaña",
                ) { pestana ->
                    when (pestana) {
                        2 -> PantallaAsistente(estado, vm::preguntar, vm::reintentarPregunta, vm::limpiarChat, vm::cambiarChat, vm::respuestaEscrita)
                        4 -> PantallaCapturas()
                        else -> ConDatos(estado, vm::cargar, { editandoConexion = true }) { s ->
                            when (pestana) {
                                0 -> PantallaInicio(s, vm::cambiarPresupuesto, vm::fijarSaldo, vm::avisar)
                                1 -> PantallaGraficos(s)
                                else -> PantallaMovimientos(s, vm::recategorizar, vm::corregirMonto, vm::borrarMovimiento, vm::avisar,
                                    vm::resolverDuplicado, vm::separar, vm::cambiarTipo) { agregando = true }
                            }
                        }
                    }
                }
            }
            // Aviso animado cuando se registra un movimiento con la app abierta (y se actualizan los datos)
            AvisoRegistroAnimado(alLlegar = vm::cargar, modifier = Modifier.align(Alignment.TopCenter))
            }
        }
        if (agregando) {
            DialogoMovimiento(estado.categorias, onCerrar = { agregando = false }) { tipo, monto, descripcion, categoria, fecha ->
                // Dos toques muy rápidos en "Agregar" no deben guardar dos movimientos
                if (agregando) { agregando = false; vm.agregarMovimiento(tipo, monto, descripcion, categoria, fecha) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarraSuperior(tab: Int, estado: EstadoUi, vm: GastosViewModel, abrirAjustes: () -> Unit) {
    val colores = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Transparent)
    if (tab in listOf(0, 1, 3)) {
        val angosta = faltaAncho()
        TopAppBar(
            colors = colores,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Las dos flechas van pegadas al mes que cambian (antes "siguiente" estaba entre Actualizar y Ajustes)
                    IconButton(onClick = { vm.cambiarMes(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Mes anterior") }
                    Column(Modifier.weight(1f, fill = false), horizontalAlignment = Alignment.CenterHorizontally) {
                        // El mes cambia deslizándose hacia arriba/abajo según avanzas o retrocedes
                        androidx.compose.animation.AnimatedContent(
                            targetState = estado.mes,
                            transitionSpec = {
                                val dir = if (targetState > initialState) 1 else -1
                                (androidx.compose.animation.slideInVertically(tween(280, easing = Suave)) { it * dir } +
                                    androidx.compose.animation.fadeIn(tween(220)))
                                    .togetherWith(
                                        androidx.compose.animation.slideOutVertically(tween(220)) { -it * dir } +
                                            androidx.compose.animation.fadeOut(tween(160))
                                    )
                            },
                            label = "mes",
                        ) { m ->
                            // Sin espacio, "Dic 2026" en vez de "Diciembre…"
                            Text("${if (angosta) nombreMes(m).take(3) else nombreMes(m)} ${m.year}", style = MaterialTheme.typography.titleMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(estado.actualizado?.let { "Actualizado ${it.format(DateTimeFormatter.ofPattern("HH:mm"))}".replace("Actualizado", if (angosta) "Act." else "Actualizado") } ?: "Lukas",
                            style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { vm.cambiarMes(1) }, enabled = estado.mes < java.time.YearMonth.now()) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Mes siguiente")
                    }
                }
            },
            actions = {
                IconButton(onClick = vm::cargar, enabled = !estado.cargando) { Icon(Icons.Filled.Refresh, "Actualizar") }
                IconButton(onClick = abrirAjustes) { Icon(Icons.Filled.Settings, "Ajustes") }
            },
        )
    } else {
        CenterAlignedTopAppBar(colors = colores, title = { Text(PESTANAS[tab].titulo, style = MaterialTheme.typography.titleMedium) },
            actions = { IconButton(onClick = abrirAjustes) { Icon(Icons.Filled.Settings, "Ajustes") } })
    }
}

/** Muestra carga o error de conexión; si hay datos, el contenido (deslizar hacia abajo para actualizar). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConDatos(estado: EstadoUi, reintentar: () -> Unit, entrar: () -> Unit, contenido: @Composable (EstadoUi) -> Unit) {
    // Qué se muestra: los datos SOLO si son del mes elegido (antes, al cambiar de mes, se veían los del mes
    // anterior bajo el título del nuevo hasta que llegaban los datos, o para siempre si fallaba la carga)
    fun pantalla(e: EstadoUi) = when {
        e.resumen?.mes == e.mes.toString() -> 0   // datos
        e.error != null -> 1                       // error
        else -> 2                                  // cargando
    }
    androidx.compose.animation.AnimatedContent(
        targetState = estado,
        contentKey = { "${it.mes}|${pantalla(it)}" },
        transitionSpec = {
            val dir = targetState.mes.compareTo(initialState.mes)
            if (dir == 0) androidx.compose.animation.fadeIn(tween(250)).togetherWith(androidx.compose.animation.fadeOut(tween(150)))
            // Otro mes: se desliza hacia el lado al que te moviste
            else (androidx.compose.animation.slideInHorizontally(tween(360, easing = Suave)) { it / 4 * dir } +
                androidx.compose.animation.fadeIn(tween(280)))
                .togetherWith(
                    androidx.compose.animation.slideOutHorizontally(tween(260, easing = Suave)) { -it / 6 * dir } +
                        androidx.compose.animation.fadeOut(tween(180))
                )
        },
        label = "mesContenido",
    ) { s ->
        when (pantalla(s)) {
            0 -> PullToRefreshBox(isRefreshing = s.cargando, onRefresh = reintentar, modifier = Modifier.fillMaxSize()) {
                contenido(s)
            }
            1 -> if (s.sesionCerrada) EstadoVacio(
                "🔒", "Tu sesión se cerró", "Pasa cuando entras en otro teléfono o te quitan el acceso. Tus movimientos siguen guardados.",
                "Entrar de nuevo", entrar,
            ) else EstadoVacio(
                "📡", "Sin conexión con el servidor", (s.error ?: "").replaceFirstChar { it.uppercase() },
                "Reintentar", reintentar,
            )
            else -> EsqueletoInicio()   // esqueleto con brillo mientras carga
        }
    }
}

// ---------------------------------------------------------------- Inicio

/**
 * Gasto en pesos de cada uno de los últimos 7 días, terminando hoy. Solo para el mes en curso y sin salirse de él:
 * los movimientos del mes anterior no están cargados y se verían como días sin gasto.
 */
fun gastoUltimosDias(movimientos: List<Transaccion>, mes: java.time.YearMonth, hoy: LocalDate, zona: ZoneId): List<Double> {
    if (java.time.YearMonth.from(hoy) != mes) return emptyList()
    val n = minOf(7, hoy.dayOfMonth)
    if (n < 2) return emptyList()
    val porDia = movimientos.filter { it.moneda == "CLP" }.groupBy {
        runCatching { OffsetDateTime.parse(it.fecha).atZoneSameInstant(zona).toLocalDate() }.getOrNull()
    }
    return (n - 1 downTo 0).map { atras -> porDia[hoy.minusDays(atras.toLong())]?.sumOf { it.gastoNeto } ?: 0.0 }
}

@Composable
private fun PantallaInicio(estado: EstadoUi, cambiarPresupuesto: (String, Double?) -> Unit, fijarSaldo: (Double) -> Unit,
                           avisar: (String) -> Unit) {
    val r = estado.resumen ?: return
    val metas by Metas.metas.collectAsStateWithLifecycle()
    var nuevaMeta by remember { mutableStateOf(false) }
    var aportando by remember { mutableStateOf<Meta?>(null) }
    if (nuevaMeta) DialogoNuevaMeta(onCerrar = { nuevaMeta = false }) { nombre, objetivo, fecha ->
        if (nuevaMeta) { nuevaMeta = false; Metas.agregar(nombre, objetivo, fecha); avisar("Meta creada: $nombre") }
    }
    aportando?.let { m ->
        DialogoAportar(m, onCerrar = { aportando = null },
            onAportar = { monto -> if (aportando != null) { aportando = null; Metas.aportar(m.id, monto)
                avisar(if (monto > 0) "Aportaste ${clp(monto.toDouble())} a ${m.nombre}" else "Sacaste ${clp(-monto.toDouble())} de ${m.nombre}") } },
            onBorrar = { Metas.borrar(m.id); aportando = null; avisar("Meta borrada") })
    }
    var verTodos by rememberSaveable { mutableStateOf(false) }
    var listaPresupuestos by remember { mutableStateOf(false) }
    var editando by remember { mutableStateOf<String?>(null) }
    var ajustandoSaldo by remember { mutableStateOf(false) }
    val presupuestoDe = { cat: String -> estado.categorias.firstOrNull { it.nombre == cat }?.presupuestoMensual }
    val sugeridoDe = { cat: String -> r.porCategoria?.firstOrNull { it.categoria == cat }?.presupuestoSugerido }

    if (ajustandoSaldo) {
        DialogoSaldo(estado.saldo?.saldo, onCerrar = { ajustandoSaldo = false }) { monto ->
            fijarSaldo(monto); ajustandoSaldo = false
        }
    }

    if (listaPresupuestos) {
        AlertDialog(
            onDismissRequest = { listaPresupuestos = false },
            title = { Text("Presupuestos mensuales") },
            text = {
                LazyColumn {
                    items(estado.categorias.filter { it.nombre != "Ingresos" }) { c ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { editando = c.nombre; listaPresupuestos = false }
                            .padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            BurbujaEmoji(emojiCategoria(c.nombre), colorCategoria(c.nombre), 32)
                            Spacer(Modifier.width(12.dp))
                            Text(c.nombre, Modifier.weight(1f))
                            Text(c.presupuestoMensual?.let { clp(it) } ?: "Sin límite",
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { listaPresupuestos = false }) { Text("Cerrar") } },
        )
    }
    editando?.let { cat ->
        DialogoPresupuesto(cat, presupuestoDe(cat), sugeridoDe(cat), onCerrar = { editando = null }) { monto ->
            cambiarPresupuesto(cat, monto); editando = null
        }
    }

    // Ojo para ocultar los montos en toda la app (por si alguien mira la pantalla). Se recuerda al cerrarla
    val oculto = montosOcultos
    val ctxOjo = androidx.compose.ui.platform.LocalContext.current
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Box(Modifier.entradaEscalonada(0)) { TarjetaPrincipal(r, estado.mes, oculto,
            gastoUltimosDias(estado.transacciones, estado.mes, LocalDate.now(), ZoneId.systemDefault())) {
            montosOcultos = !oculto
            cl.gastos.app.data.Preferencias.cambiarMontosOcultos(ctxOjo, !oculto)
        } } }
        item { Box(Modifier.entradaEscalonada(1)) { TarjetaSaldo(estado.saldo, oculto) { ajustandoSaldo = true } } }

        // Siempre 2 consejos: el personalizado más importante + un consejo financiero del día ("Ver todos" muestra el resto)
        val dos = dosConsejos(estado.recomendaciones, r)
        val consejos = if (verTodos) estado.recomendaciones + dos.filter { it.tipo == "EDUCACION" }.take(1) else dos
        item(key = "secConsejos") {
            Seccion("Consejos para ti", modifier = Modifier.entradaEscalonada(1), accion = if (estado.recomendaciones.size > 1) {
                { TextButton(onClick = { verTodos = !verTodos }) { Text(if (verTodos) "Ver menos" else "Ver todos (${estado.recomendaciones.size + 1})") } }
            } else null)
        }
        itemsIndexed(consejos, key = { _, c -> c.tipo + c.titulo }) { i, rec ->
            Box(Modifier.animateItem().entradaEscalonada(i + 2)) { TarjetaConsejo(rec) }
        }

        item {
            Seccion("¿En qué gastas?", Modifier.entradaEscalonada(5), accion = {
                TextButton(onClick = { listaPresupuestos = true }) { Text("Presupuestos") }
            })
        }
        if (r.porCategoria.isNullOrEmpty()) {
            item { Tarjeta { Text("Aún no hay compras este mes.", color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        } else {
            item {
                Tarjeta(Modifier.entradaEscalonada(6)) {
                    r.porCategoria.forEachIndexed { i, c ->
                        if (i > 0) Spacer(Modifier.height(14.dp))
                        FilaCategoria(c, i) { editando = c.categoria }
                    }
                }
            }
        }

        item(key = "metas") { Box(Modifier.entradaEscalonada(4)) { SeccionMetas(metas, { nuevaMeta = true }, { aportando = it }) } }
        // Los cobros fijos se miran solo en el mes actual (son "lo que viene")
        if (estado.mes == java.time.YearMonth.now()) {
            item(key = "cobros") { Box(Modifier.entradaEscalonada(5)) { SeccionCobros(estado.cobros) } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TarjetaPrincipal(r: ResumenMes, mes: java.time.YearMonth, oculto: Boolean, dias: List<Double>, alternarOculto: () -> Unit) {
    // Degradado que se desplaza lentamente (da vida a la tarjeta sin distraer)
    val onda = rememberInfiniteTransition(label = "onda")
    val desplaz = onda.animateFloat(0f, 600f, infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Reverse), label = "d")
    // Dos círculos de luz que flotan despacio, como en las tarjetas de billetera de 21st.dev
    val flota = onda.animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = Suave), RepeatMode.Reverse), label = "f")
    // El valor animado se lee solo al dibujar (drawBehind): se repinta el fondo sin recomponer la tarjeta (ahorra batería)
    Box(Modifier.fillMaxWidth()
        .shadow(18.dp, Forma.principal, ambientColor = Marca.sombra, spotColor = Marca.sombra)
        .border(1.dp, Color.White.copy(alpha = 0.22f), Forma.principal)
        .clip(Forma.principal).drawBehind {
        val d = desplaz.value
        val f = flota.value
        drawRect(Brush.linearGradient(Marca.degradado, start = Offset(d - 300f, 0f), end = Offset(d + 900f, 700f)))
        drawCircle(Marca.luz1, radius = size.width * 0.42f,
            center = Offset(size.width * (0.95f - 0.08f * f), size.height * (0.05f + 0.10f * f)))
        drawCircle(Marca.luz2, radius = size.width * 0.28f,
            center = Offset(size.width * (0.70f + 0.10f * f), size.height * (1.02f - 0.08f * f)))
    }.padding(20.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Gastado en ${nombreMes(mes).lowercase(esCL)}", color = Color.White,
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                // Ojo: oculta o muestra los montos de toda la app
                val (fuenteOjo, reboteOjo) = rememberRebote()
                Box(Modifier.then(reboteOjo).size(48.dp).clip(CircleShape)
                    .clickable(interactionSource = fuenteOjo, indication = androidx.compose.foundation.LocalIndication.current,
                        role = Role.Button, onClick = alternarOculto),
                    contentAlignment = Alignment.Center) {
                    androidx.compose.animation.Crossfade(oculto, Modifier.clip(CircleShape).background(Marca.velo).padding(9.dp), label = "ojo") { o ->
                        Icon(painterResource(if (o) cl.gastos.app.R.drawable.ic_ojo_cerrado else cl.gastos.app.R.drawable.ic_ojo),
                            if (o) "Mostrar montos" else "Ocultar montos", Modifier.size(20.dp), tint = Color.White)
                    }
                }
            }
            // El total "cuenta" desde 0 al abrir y desde el valor anterior al cambiar de mes
            MontoOcultable(clpReal(montoAnimado(r.total)), oculto, color = Color.White, estilo = MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(4.dp))
            // FlowRow: si las etiquetas no caben en una línea pasan a la siguiente (con 3 etiquetas, la última
            // quedaba aplastada en una franja vertical de una letra por línea)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                r.variacionPct?.let {
                    // Mes en curso: el servidor compara con los mismos días del mes anterior (no con el mes completo)
                    val anterior = nombreMes(mes.minusMonths(1)).lowercase(esCL)
                    Etiqueta((if (it > 0) "▲ " else "▼ ") + "${"%.0f".format(esCL, kotlin.math.abs(it))}% vs $anterior" +
                        if (mes == java.time.YearMonth.now()) " a esta fecha" else "")
                }
                r.cantidadTransferencias?.takeIf { it > 0 }?.let {
                    Etiqueta("💸 $it ${if (it == 1) "transferencia" else "transferencias"}")
                }
            }
            if (dias.any { it > 0 }) BarrasDias(dias)
            Spacer(Modifier.height(16.dp))
            val datos = listOfNotNull(
                "Recibido" to if (oculto) "••••" else "+" + clp(montoAnimado(r.totalIngresos ?: 0.0, retrasoMs = 150)),
                // Lo gastado ya es el número grande de arriba: aquí va hacia dónde vas a fin de mes
                ("A fin de mes" to if (oculto) "••••" else "≈ " + clp(r.proyeccionCierre)).takeIf { r.proyeccionCierre > r.total },
                "Compras" to "${r.cantidadCompras ?: r.cantidadTransacciones}",
            )
            val panel = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Marca.velo).padding(Espacio.m)
            // Lado a lado solo si caben; con montos largos, pantalla chica o letra grande van uno bajo otro
            if (faltaAncho() || datos.any { it.second.length > 13 }) Column(panel, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                datos.forEach { (titulo, valor) -> MiniDatoFila(titulo, valor) }
            } else Row(panel, horizontalArrangement = Arrangement.spacedBy(Espacio.s)) {
                datos.forEachIndexed { i, (titulo, valor) -> MiniDato(titulo, valor, Modifier.weight(if (i == datos.lastIndex) 0.8f else 1.2f)) }
            }
        }
    }
}

/** Un monto que, al ocultarse, se cambia por puntos con una transición suave (se desliza y se desvanece). */
@Composable
private fun MontoOcultable(texto: String, oculto: Boolean, color: Color, estilo: androidx.compose.ui.text.TextStyle,
                           peso: FontWeight? = null) {
    androidx.compose.animation.AnimatedContent(
        targetState = oculto,
        transitionSpec = {
            (androidx.compose.animation.slideInVertically(tween(260, easing = Suave)) { it / 2 } +
                androidx.compose.animation.fadeIn(tween(220)))
                .togetherWith(androidx.compose.animation.slideOutVertically(tween(200)) { -it / 2 } +
                    androidx.compose.animation.fadeOut(tween(160)))
        },
        label = "monto",
    ) { o ->
        // Un monto nunca se parte en dos líneas: si no cabe (letra grande, pantalla chica), se achica
        Text(if (o) "$ ••••••" else texto, color = color, style = estilo, fontWeight = peso, maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = estilo.fontSize))
    }
}

/**
 * Alto de cada barra (de 0 a 1). Usa la raíz cuadrada: un día muy grande no deja a los demás como rayitas.
 * El orden se respeta, pero las alturas no son proporcionales exactas.
 */
fun alturaBarra(gasto: Double, maximo: Double): Float =
    if (maximo <= 0 || gasto <= 0) 0.08f else kotlin.math.sqrt(gasto / maximo).toFloat().coerceIn(0.14f, 1f)

private val LETRA_DIA = listOf("L", "M", "M", "J", "V", "S", "D")

/** Lo gastado cada día, con hoy en turquesa. Solo muestra la forma: no escribe montos. */
@Composable
private fun BarrasDias(dias: List<Double>) {
    val maximo = dias.max()
    val hoy = LocalDate.now()
    Row(Modifier.fillMaxWidth().padding(top = Espacio.m).clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        dias.forEachIndexed { i, gasto ->
            val esHoy = i == dias.lastIndex
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(48.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(alturaBarra(gasto, maximo)).clip(RoundedCornerShape(8.dp))
                        .background(if (esHoy) SolidColor(Marca.turquesa)
                            else Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.3f)))))
                }
                Text(if (esHoy) "Hoy" else LETRA_DIA[hoy.minusDays((dias.lastIndex - i).toLong()).dayOfWeek.value - 1],
                    color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false,
                    fontWeight = if (esHoy) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun Etiqueta(texto: String) {
    Text(texto, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clip(Forma.pastilla).background(Marca.velo)
            .padding(horizontal = 10.dp, vertical = 4.dp))
}

@Composable
private fun MiniDato(titulo: String, valor: String, modifier: Modifier) {
    Column(modifier) {
        Text(titulo, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(valor, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
            maxLines = 1)
    }
}

@Composable
private fun MiniDatoFila(titulo: String, valor: String) = Row(Modifier.fillMaxWidth()) {
    Text(titulo, Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.bodyMedium)
    Text(valor, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
}

@Composable
private fun TarjetaConsejo(r: Recomendacion) {
    val cs = MaterialTheme.colorScheme
    // Fondo neutro y una franja de color según la urgencia: se lee mejor que una tarjeta entera roja o café
    val acento = when (r.nivel) {
        "alta" -> cs.error
        "media" -> cs.tertiary
        else -> cs.primary
    }
    // Es solo para leer: antes parecía un botón, pero tocarlo no hacía nada
    Card(shape = Forma.tarjeta, colors = coloresTarjeta(), modifier = Modifier.fillMaxWidth().profundidad()) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(5.dp).fillMaxHeight().background(acento))
            Row(Modifier.padding(16.dp)) {
                Text(emojiRecomendacion(r.tipo), fontSize = 24.sp, modifier = Modifier.clearAndSetSemantics { })
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    if (r.tipo == "EDUCACION") {
                        Text("CONSEJO FINANCIERO DEL DÍA", style = MaterialTheme.typography.labelSmall, color = acento,
                            fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                        Spacer(Modifier.height(2.dp))
                    }
                    Text(sinCortes(ocultarMontos(r.titulo)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                    Text(sinCortes(ocultarMontos(r.mensaje)), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    if (r.ahorroPotencialMensual > 0) {
                        Spacer(Modifier.height(6.dp))
                        Text("Podrías ahorrar ${clp(r.ahorroPotencialMensual)} al mes", style = MaterialTheme.typography.labelLarge,
                            color = acento, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilaCategoria(c: GastoCategoria, indice: Int, onClick: () -> Unit) {
    val excedido = c.presupuesto != null && c.total > c.presupuesto
    // Con presupuesto, la barra es "cuánto del presupuesto usaste" (antes era el % del total, y una categoría
    // excedida se veía verde y casi vacía). Sin presupuesto, sigue siendo su parte del gasto total.
    val usoPresupuesto = c.presupuesto?.takeIf { it > 0 }?.let { c.total / it }
    val color = when {
        usoPresupuesto != null && usoPresupuesto > 1 -> MaterialTheme.colorScheme.error
        usoPresupuesto != null && usoPresupuesto >= 0.8 -> colorAvisoBarra
        else -> colorCategoria(c.categoria)
    }
    val (fuente, rebote) = rememberRebote()
    Row(Modifier.then(rebote).clip(RoundedCornerShape(12.dp)).clickable(interactionSource = fuente, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically) {
        BurbujaEmoji(emojiCategoria(c.categoria), colorCategoria(c.categoria))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            // Nombre a la izquierda y monto a la derecha; si no caben juntos, el monto baja a la línea siguiente
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(c.categoria, Modifier.padding(end = Espacio.s), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(clp(c.total), maxLines = 1, fontWeight = FontWeight.SemiBold,
                    color = if (excedido) MaterialTheme.colorScheme.error else Color.Unspecified)
            }
            Spacer(Modifier.height(6.dp))
            // Crece desde 0 al aparecer, una fila tras otra; si cambia el monto, se ajusta suave
            val meta by animateFloatAsState((usoPresupuesto ?: (c.porcentaje / 100)).toFloat().coerceIn(0.02f, 1f),
                tween(700, easing = Suave), label = "barra")
            BarraAvance(meta * rememberProgresoEscalonado(c.categoria, indice), color, 6.dp)
            Spacer(Modifier.height(4.dp))
            Text(
                "${porcentaje(c.porcentaje, 100.0)} · ${c.cantidad} ${unidad(c.categoria, c.cantidad)}" +
                    (c.presupuesto?.let { p ->
                        if (excedido) " · te pasaste ${clp(c.total - p)} de ${clp(p)}"
                        else " · quedan ${clp(p - c.total)} de ${clp(p)}"
                    } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = if (excedido) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------- Movimientos

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun PantallaMovimientos(estado: EstadoUi, recategorizar: (Long, String) -> Unit, corregirMonto: (Long, Double) -> Unit,
                                borrar: (Long) -> Unit, avisar: (String) -> Unit,
                                resolverDuplicado: (Long, Boolean) -> Unit, separar: (Long) -> Unit, cambiarTipo: (Long, String) -> Unit,
                                agregar: () -> Unit) {
    var confirmandoBorrar by remember { mutableStateOf<Transaccion?>(null) }
    var editando by remember { mutableStateOf<Transaccion?>(null) }
    var busqueda by rememberSaveable { mutableStateOf("") }
    var filtro by rememberSaveable { mutableStateOf<String?>(null) }
    val puedeCorregir by cl.gastos.app.data.Preferencias.corregirMontos.collectAsStateWithLifecycle()
    val zona = ZoneId.systemDefault()
    val hora = DateTimeFormatter.ofPattern("HH:mm", esCL)
    val diaFmt = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", esCL)

    if (estado.transacciones.isEmpty()) {
        EstadoVacio("🧾", "Sin movimientos", "Cuando llegue una notificación de compra o transferencia aparecerá aquí.",
            "Agregar movimiento", agregar)
        return
    }
    val categoriasDelMes = remember(estado.transacciones) {
        estado.transacciones.mapNotNull { it.categoria }.distinct().sorted()
    }
    val visibles = remember(estado.transacciones, busqueda, filtro) {
        val q = busqueda.trim().lowercase(esCL)
        estado.transacciones.filter { t ->
            (filtro == null || t.categoria == filtro) &&
                (q.isEmpty() || t.nombreVisible.lowercase(esCL).contains(q) || t.comercio.lowercase(esCL).contains(q) ||
                    (t.categoria ?: "").lowercase(esCL).contains(q))
        }
    }
    val porDia = remember(visibles) {
        visibles.groupBy {
            runCatching { OffsetDateTime.parse(it.fecha).atZoneSameInstant(zona).toLocalDate() }.getOrNull()
        }
    }
    val hoy = LocalDate.now()

    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "buscar") {
            OutlinedTextField(
                value = busqueda, onValueChange = { busqueda = it.take(40) },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Buscar movimiento") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (busqueda.isNotEmpty()) IconButton(onClick = { busqueda = "" }) { Icon(Icons.Filled.Close, "Borrar") } },
                shape = Forma.campo,
            )
        }
        item(key = "filtros") {
            Row(Modifier.fillMaxWidth().then(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = filtro == null, onClick = { filtro = null }, label = { Text("Todo") })
                categoriasDelMes.forEach { c ->
                    val cc = if (c == "Ingresos") colorIngreso else colorCategoria(c)
                    FilterChip(selected = filtro == c, onClick = { filtro = if (filtro == c) null else c },
                        label = { Text("${emojiCategoria(c)} $c") },
                        leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(cc)) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = cc.copy(alpha = 0.28f)))
                }
            }
        }
        val sinCategoria = estado.transacciones.count { it.esGasto && (it.categoria ?: "Otros") == "Otros" }
        if (sinCategoria >= 5 && filtro == null) item(key = "otros") {
            TextButton(onClick = { filtro = "Otros" }) { Text("📦 $sinCategoria gastos en \"Otros\": ponles categoría y Lukas aprende") }
        }
        item(key = "exportar") {
            // Si no caben en una línea (letra grande, pantalla chica), los botones bajan
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${visibles.size} ${if (visibles.size == 1) "movimiento" else "movimientos"}",
                    Modifier.align(Alignment.CenterVertically).padding(start = Espacio.xs),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BotonExportarCsv(estado.transacciones, estado.mes, avisar)
                    BotonAgregar(agregar)
                }
            }
        }
        if (porDia.isEmpty()) item(key = "nada") {
            Tarjeta {
                Text("No hay movimientos con esa búsqueda", style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { busqueda = ""; filtro = null }) { Text("Ver todos") }
            }
        }
        porDia.entries.forEachIndexed { orden, (dia, lista) ->
            // El día queda pegado arriba mientras recorres sus movimientos
            stickyHeader(key = "d$dia") {
                val titulo = when (dia) {
                    null -> "Sin fecha"
                    hoy -> "Hoy"
                    hoy.minusDays(1) -> "Ayer"
                    else -> dia.format(diaFmt).replaceFirstChar { it.uppercase() }
                }
                val totalDia = lista.filter { it.moneda == "CLP" }.sumOf { it.gastoNeto }
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
                    .padding(top = 10.dp, bottom = 4.dp, start = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(titulo, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (totalDia > 0) Text(clp(totalDia), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 10.dp, vertical = 3.dp))
                }
            }
            item(key = "l$dia") {
                Card(Modifier.fillMaxWidth().entradaEscalonada(orden).profundidad(), shape = Forma.tarjeta,
                    colors = coloresTarjeta()) {
                  Column(Modifier.padding(6.dp)) {
                    lista.forEachIndexed { i, t ->
                        // El color dice la categoría (igual que en Gráficos e Inicio); verde = plata que entra
                        val cc = if (t.esIngreso || t.esReembolso) colorIngreso else colorCategoria(t.categoria)
                        val (fuente, rebote) = rememberRebote()
                        Row(
                            Modifier.fillMaxWidth().then(rebote).clip(RoundedCornerShape(14.dp))
                                .clickable(interactionSource = fuente,
                                    indication = androidx.compose.foundation.LocalIndication.current) { editando = t }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BurbujaEmoji(emojiCategoria(t.categoria), cc, 42)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(t.nombreVisible, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val h = runCatching { OffsetDateTime.parse(t.fecha).atZoneSameInstant(zona).format(hora) }.getOrDefault("")
                                Text(buildAnnotatedString {
                                    append(if (t.esManual) "✍️ $h · " else "$h · ")
                                    withStyle(SpanStyle(color = cc)) { append("● ") }
                                    append(when {
                                        t.esPagoTarjeta -> "Pago de tarjeta · no cuenta como gasto"
                                        t.esTraspaso -> "Traspaso · no es gasto"
                                        t.esReembolso -> "Devolución de una compra"
                                        else -> t.categoria ?: "Otros"
                                    })
                                    if (t.moneda != "CLP") append(" · no suma al total en pesos")
                                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (t.esGasto && (t.reembolsado ?: 0.0) > 0) Text("Te devolvieron ${clp(t.reembolsado!!)}",
                                    style = MaterialTheme.typography.bodySmall, color = colorIngreso)
                                if (t.posibleDuplicadoDe != null) Text("¿Está repetida? Toca aquí",
                                    style = MaterialTheme.typography.bodySmall, color = colorAviso)
                            }
                            val monto = if (t.moneda == "CLP") clp(t.monto) else if (montosOcultos) "${t.moneda} ••••" else "${t.moneda} ${"%.2f".format(esCL, t.monto)}"
                            Text(if (t.esIngreso || t.esReembolso) "+$monto" else monto, fontWeight = FontWeight.SemiBold,
                                color = when {
                                    t.esIngreso || t.esReembolso -> colorIngreso
                                    t.esPagoTarjeta || t.esTraspaso -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> Color.Unspecified
                                })
                        }
                    }
                  }
                }
            }
        }
        item { Text((if (puedeCorregir) "Toca un movimiento para cambiar su categoría, corregir su monto o borrarlo."
            else "Toca un movimiento para cambiar su categoría o borrarlo.") + " Los marcados con ✍️ los agregaste a mano.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)) }
    }

    confirmandoBorrar?.let { t ->
        AlertDialog(
            onDismissRequest = { confirmandoBorrar = null },
            title = { Text("¿Borrar \"${t.nombreVisible}\"?") },
            text = { Text(if (t.esManual) "Lo agregaste a mano. Se borra de Lukas y tu saldo se ajusta. No se puede deshacer."
                else "Úsalo si la compra se anuló, está repetida o se leyó mal. Se borra de Lukas (no de tu banco), tu saldo se ajusta y " +
                    "no volverá a aparecer. No se puede deshacer.") },
            confirmButton = { TextButton(onClick = { borrar(t.id); confirmandoBorrar = null }) {
                Text("Borrar", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmandoBorrar = null }) { Text("Cancelar") } },
        )
    }

    editando?.let { t ->
        AlertDialog(
            onDismissRequest = { editando = null },
            title = { Text(t.nombreVisible, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                LazyColumn {
                    if (t.posibleDuplicadoDe != null) item {
                        val otra = estado.transacciones.firstOrNull { it.id == t.posibleDuplicadoDe }
                        fun cuando(m: Transaccion) = runCatching { OffsetDateTime.parse(m.fecha).atZoneSameInstant(zona).format(hora) }.getOrDefault("")
                        Text("¿Es la misma compra?", fontWeight = FontWeight.Bold)
                        Text("Se parece a ${otra?.let { "\"${it.nombreVisible}\" de las ${cuando(it)}" } ?: "otro movimiento"}, por el mismo monto " +
                            "(${clp(t.monto)}). Esta es de las ${cuando(t)}.", style = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { resolverDuplicado(t.id, true); editando = null }) { Text("Sí, unir") }
                            OutlinedButton(onClick = { resolverDuplicado(t.id, false); editando = null }) { Text("No, son dos") }
                        }
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    }
                    if (t.avisosUnidos > 0) item {
                        Text("Llegó por más de una vía y cuenta una sola vez.", style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { separar(t.id); editando = null }) { Text("Eran dos compras: separar") }
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    }
                    items(cl.gastos.app.data.opcionesDeTipo(t)) { (tipo, texto) ->
                        TextButton(onClick = { cambiarTipo(t.id, tipo); editando = null }) { Text(texto) }
                    }
                    item {
                        TextButton(onClick = { confirmandoBorrar = t; editando = null }) {
                            Text("🗑 Borrar este movimiento", color = MaterialTheme.colorScheme.error)
                        }
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    }
                    if (puedeCorregir && t.esGasto) item {
                        CorregirMonto(t) { monto -> corregirMonto(t.id, monto); editando = null }
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    }
                    if (t.esGasto) items(estado.categorias.filter { it.nombre != "Ingresos" }) { c ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                            recategorizar(t.id, c.nombre); editando = null
                        }.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            BurbujaEmoji(emojiCategoria(c.nombre), colorCategoria(c.nombre), 32)
                            Spacer(Modifier.width(12.dp))
                            Text(c.nombre, Modifier.weight(1f))
                            RadioButton(selected = c.nombre == t.categoria, onClick = null)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editando = null }) { Text("Cerrar") } },
        )
    }
}

// ---------------------------------------------------------------- Presupuesto

@Composable
private fun DialogoPresupuesto(categoria: String, actual: Double?, sugerido: Double?, onCerrar: () -> Unit, onGuardar: (Double?) -> Unit) {
    var texto by remember { mutableStateOf(actual?.let { Math.round(it).toString() } ?: "") }
    val monto = texto.filter { it.isDigit() }.toLongOrNull()
    AlertDialog(
        onDismissRequest = onCerrar,
        icon = { Text(emojiCategoria(categoria), fontSize = 28.sp) },
        title = { Text("Presupuesto de $categoria") },
        text = {
            Column {
                Text("¿Cuánto quieres gastar como máximo al mes? Te avisaremos si te pasas.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = texto,
                    onValueChange = { nuevo -> texto = nuevo.filter { it.isDigit() }.take(10) },
                    prefix = { Text("$") },
                    placeholder = { Text("Ej: 60000") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    supportingText = { if (monto != null) Text(clpReal(monto.toDouble()) + " al mes") },
                )
                if (sugerido != null && sugerido > 0) {
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Sugerido según lo que sueles gastar: ${clp(sugerido)}", Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { texto = Math.round(sugerido).toString() }) { Text("Usar") }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onGuardar(monto?.toDouble()) }, enabled = monto != null && monto > 0) { Text("Guardar") }
        },
        dismissButton = {
            Row {
                if (actual != null) TextButton(onClick = { onGuardar(null) }) { Text("Quitar límite") }
                TextButton(onClick = onCerrar) { Text("Cancelar") }
            }
        },
    )
}

/** "compra(s)" o "transferencia(s)" según la categoría. */
private fun unidad(categoria: String?, n: Int) = if (categoria == "Transferencias") {
    if (n == 1) "transferencia" else "transferencias"
} else if (n == 1) "compra" else "compras"

// ---------------------------------------------------------------- Saldo real

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TarjetaSaldo(saldo: Saldo?, oculto: Boolean, ajustar: () -> Unit) {
    Tarjeta {
        if (saldo == null || !saldo.configurado || saldo.saldo == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BurbujaEmoji("🏦", MaterialTheme.colorScheme.primary, 44)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("¿Cuánto tienes en tu cuenta?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("Ingresa tu saldo real una vez y Lukas lo irá estimando con cada compra y transferencia que detecte.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(onClick = ajustar) { Text("Ingresar saldo") }
        } else {
            val cs = MaterialTheme.colorScheme
            val desde = runCatching {
                OffsetDateTime.parse(saldo.desde).atZoneSameInstant(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("d MMM", esCL))
            }.getOrDefault("")
            var explicando by rememberSaveable { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BurbujaEmoji("🏦", cs.primary, 44)
                Spacer(Modifier.width(Espacio.m))
                Column(Modifier.weight(1f)) {
                    Text("Saldo estimado", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    MontoOcultable(clpReal(montoAnimado(saldo.saldo, 1000, retrasoMs = 250)), oculto,
                        color = if (saldo.saldo < 0) cs.error else Marca.tintaSaldo(isSystemInDarkTheme()),
                        estilo = MaterialTheme.typography.headlineSmall, peso = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(Espacio.m))
            // Barra: cuánto de lo que entró ya salió (verde si queda bastante, ámbar o rojo si se acaba)
            if (saldo.ingresos > 0) {
                val uso = (saldo.gastos / saldo.ingresos).toFloat().coerceIn(0f, 1f)
                BarraAvance(uso * rememberProgresoEntrada("saldo"), when {
                    uso >= 0.9f -> cs.error
                    uso >= 0.7f -> colorAviso
                    else -> colorIngreso
                })
                Spacer(Modifier.height(6.dp))
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (oculto) "Recibido ••••" else sinCortes("+${clp(saldo.ingresos)} recibido"),
                    style = MaterialTheme.typography.bodySmall, color = colorIngreso)
                Text(if (oculto) "Gastado ••••" else sinCortes("−${clp(saldo.gastos)} gastado"),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            androidx.compose.animation.AnimatedVisibility(explicando) {
                Text("Parte del saldo que ingresaste el $desde, suma lo recibido y resta lo gastado que Lukas registró desde ese día. " +
                    "No es el saldo oficial de tu banco: si falta un movimiento, será distinto. Cuando no coincida, toca Ajustar.",
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = Espacio.s))
            }
            FlowRow(Modifier.fillMaxWidth().padding(top = Espacio.xs), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { explicando = !explicando }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (explicando) "Ocultar explicación" else "¿Cómo se calcula?")
                }
                Button(onClick = ajustar) { Text("Ajustar") }
            }
        }
    }
}

@Composable
private fun DialogoSaldo(actual: Double?, onCerrar: () -> Unit, onGuardar: (Double) -> Unit) {
    var texto by remember { mutableStateOf("") }
    val monto = texto.filter { it.isDigit() }.toLongOrNull()
    AlertDialog(
        onDismissRequest = onCerrar,
        icon = { Text("🏦", fontSize = 28.sp) },
        title = { Text("Ajustar saldo") },
        text = {
            Column {
                Text("¿Cuánto dinero tienes hoy en tu cuenta? Revísalo en la app del banco. Desde ahora Lukas sumará lo que " +
                    "recibas y restará lo que gastes.", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (actual != null) {
                    Spacer(Modifier.height(4.dp))
                    Text("Lukas calcula hoy: ${clp(actual)}", style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = texto, onValueChange = { nuevo -> texto = nuevo.filter { it.isDigit() }.take(11) },
                    prefix = { Text("$") }, singleLine = true, placeholder = { Text("Ej: 250000") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    supportingText = { if (monto != null) Text(clpReal(monto.toDouble())) },
                )
            }
        },
        confirmButton = { Button(onClick = { monto?.let { onGuardar(it.toDouble()) } }, enabled = monto != null) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } },
    )
}

// ---------------------------------------------------------------- Corregir monto (solo si está activo en Ajustes)

@Composable
private fun CorregirMonto(t: Transaccion, guardar: (Double) -> Unit) {
    var texto by remember(t.id) { mutableStateOf(Math.round(t.monto).toString()) }
    val monto = texto.filter { it.isDigit() }.toLongOrNull()
    Column {
        Text("Corregir monto", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = texto, onValueChange = { nuevo -> texto = nuevo.filter { it.isDigit() }.take(10) },
                prefix = { Text("$") }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { monto?.let { guardar(it.toDouble()) } },
                enabled = monto != null && monto > 0 && monto.toDouble() != t.monto) { Text("Guardar") }
        }
        Spacer(Modifier.height(4.dp))
        Text("Categoría", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}
