package cl.gastos.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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

private data class Pestana(val titulo: String, val icono: ImageVector)

private val PESTANAS = listOf(
    Pestana("Inicio", Icons.Filled.Home),
    Pestana("Gráficos", Icons.Filled.DateRange),
    Pestana("Asistente", Icons.Filled.Face),
    Pestana("Historial", Icons.AutoMirrored.Filled.List),
    Pestana("Actividad", Icons.Filled.Notifications),
)

fun nombreMes(mes: java.time.YearMonth): String =
    mes.month.getDisplayName(TextStyle.FULL, esCL).replaceFirstChar { it.uppercase() }

@Composable
fun AppGastos(vm: GastosViewModel = viewModel()) {
    TemaGastos {
        val estado by vm.estado.collectAsStateWithLifecycle()
        var tab by rememberSaveable { mutableIntStateOf(0) }
        val conClaves by Credenciales.configurado.collectAsStateWithLifecycle()
        val configurado = conClaves || cl.gastos.app.BuildConfig.DEMO   // la demo no necesita claves
        var editandoConexion by rememberSaveable { mutableStateOf(false) }
        var viendoAjustes by rememberSaveable { mutableStateOf(false) }
        var agregando by rememberSaveable { mutableStateOf(false) }
        val avisos = remember { SnackbarHostState() }
        // ¿Hay una versión nueva de la app? (se revisa al abrir; la demo no se actualiza)
        if (configurado && !cl.gastos.app.BuildConfig.DEMO) AvisoActualizacion()
        // Avisos cortos: movimiento agregado, errores de acciones, archivo exportado…
        LaunchedEffect(estado.mensaje) {
            estado.mensaje?.let { avisos.currentSnackbarData?.dismiss(); avisos.showSnackbar(it); vm.mensajeMostrado() }
        }

        // Sin claves (primera vez, o se borraron) la app solo muestra la pantalla de conexión
        if (!configurado || editandoConexion) {
            // El fondo cubre también la barra de estado (antes se veía blanca); el contenido va debajo de ella
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.systemBarsPadding()) {
                    PantallaConexion(puedeCancelar = configurado) {
                        editandoConexion = false
                        if (Credenciales.actuales() != null) vm.cargar()
                    }
                }
            }
            return@TemaGastos
        }
        if (viendoAjustes) {
            androidx.activity.compose.BackHandler { viendoAjustes = false }
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.systemBarsPadding()) {
                    PantallaAjustes(volver = { viendoAjustes = false }, abrirConexion = { editandoConexion = true })
                }
            }
            return@TemaGastos
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { BarraSuperior(tab, estado, vm) { viendoAjustes = true } },
            snackbarHost = { SnackbarHost(avisos) },
            // Botón para agregar un gasto o ingreso a mano (efectivo, transferencias que no avisan)
            floatingActionButton = {
                androidx.compose.animation.AnimatedVisibility(visible = tab == 0 || tab == 3,
                    enter = androidx.compose.animation.scaleIn(spring(dampingRatio = 0.6f)) + androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.scaleOut() + androidx.compose.animation.fadeOut()) {
                    ExtendedFloatingActionButton(onClick = { agregando = true },
                        icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Agregar") })
                }
            },
            bottomBar = {
                // Barra flotante en cápsula: la pestaña elegida se estira y muestra su nombre
                BarraNavegacion(PESTANAS.map { it.titulo }, PESTANAS.map { it.icono }, tab) { tab = it }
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
            Box(Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                AvisoErrorAnterior()
                AvisoPermisoNotificaciones()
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
                        2 -> PantallaAsistente(estado, vm::preguntar, vm::limpiarChat, vm::cambiarChat, vm::respuestaEscrita)
                        4 -> PantallaCapturas()
                        else -> ConDatos(estado, vm::cargar) { s ->
                            when (pestana) {
                                0 -> PantallaInicio(s, vm::cambiarPresupuesto, vm::fijarSaldo, vm::avisar)
                                1 -> PantallaGraficos(s)
                                else -> PantallaMovimientos(s, vm::recategorizar, vm::corregirMonto, vm::borrarMovimiento, vm::avisar)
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
                vm.agregarMovimiento(tipo, monto, descripcion, categoria, fecha); agregando = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarraSuperior(tab: Int, estado: EstadoUi, vm: GastosViewModel, abrirAjustes: () -> Unit) {
    val colores = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background)
    if (tab in listOf(0, 1, 3)) {
        CenterAlignedTopAppBar(
            colors = colores,
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
                        Text("${nombreMes(m)} ${m.year}", style = MaterialTheme.typography.titleMedium)
                    }
                    Text("Lukas", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            navigationIcon = {
                IconButton(onClick = { vm.cambiarMes(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Mes anterior") }
            },
            actions = {
                IconButton(onClick = { vm.cambiarMes(1) }, enabled = estado.mes < java.time.YearMonth.now()) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Mes siguiente")
                }
                IconButton(onClick = vm::cargar) { Icon(Icons.Filled.Refresh, "Actualizar") }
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
private fun ConDatos(estado: EstadoUi, reintentar: () -> Unit, contenido: @Composable (EstadoUi) -> Unit) {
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
            1 -> EstadoVacio(
                "📡", "Sin conexión con el servidor", (s.error ?: "").replaceFirstChar { it.uppercase() },
                "Reintentar", reintentar,
            )
            else -> EsqueletoInicio()   // esqueleto con brillo mientras carga
        }
    }
}

@Composable
fun EstadoVacio(emoji: String, titulo: String, detalle: String, accion: String? = null, onAccion: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(emoji, fontSize = 48.sp)
        Spacer(Modifier.height(12.dp))
        Text(titulo, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(detalle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (accion != null) {
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(onClick = onAccion) { Text(accion) }
        }
    }
}

@Composable
fun Seccion(titulo: String, modifier: Modifier = Modifier, accion: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(titulo, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        accion?.invoke()
    }
}

@Composable
fun Tarjeta(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) { Column(Modifier.padding(16.dp), content = content) }
}

@Composable
fun BurbujaEmoji(emoji: String, color: Color, tamano: Int = 40, intensidad: Float = 0.16f) {
    Box(
        Modifier.size(tamano.dp).clip(CircleShape).background(color.copy(alpha = intensidad)),
        contentAlignment = Alignment.Center,
    ) { Text(emoji, fontSize = (tamano * 0.45).sp) }
}

// ---------------------------------------------------------------- Inicio

@Composable
private fun PantallaInicio(estado: EstadoUi, cambiarPresupuesto: (String, Double?) -> Unit, fijarSaldo: (Double) -> Unit,
                           avisar: (String) -> Unit) {
    val r = estado.resumen ?: return
    val metas by Metas.metas.collectAsStateWithLifecycle()
    var nuevaMeta by remember { mutableStateOf(false) }
    var aportando by remember { mutableStateOf<Meta?>(null) }
    if (nuevaMeta) DialogoNuevaMeta(onCerrar = { nuevaMeta = false }) { nombre, objetivo, fecha ->
        Metas.agregar(nombre, objetivo, fecha); nuevaMeta = false; avisar("Meta creada: $nombre")
    }
    aportando?.let { m ->
        DialogoAportar(m, onCerrar = { aportando = null },
            onAportar = { monto -> Metas.aportar(m.id, monto); aportando = null
                avisar(if (monto > 0) "Aportaste ${clp(monto.toDouble())} a ${m.nombre}" else "Sacaste ${clp(-monto.toDouble())} de ${m.nombre}") },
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

    // Ojo para ocultar los montos (por si alguien mira la pantalla), como en las billeteras de 21st.dev
    var oculto by rememberSaveable { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Box(Modifier.entradaEscalonada(0)) { TarjetaPrincipal(r, estado.mes, oculto) { oculto = !oculto } } }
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

        item { Spacer(Modifier.height(88.dp)) }   // espacio para el botón "Agregar"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TarjetaPrincipal(r: ResumenMes, mes: java.time.YearMonth, oculto: Boolean, alternarOculto: () -> Unit) {
    // Degradado que se desplaza lentamente (da vida a la tarjeta sin distraer)
    val onda = rememberInfiniteTransition(label = "onda")
    val desplaz = onda.animateFloat(0f, 600f, infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Reverse), label = "d")
    // Dos círculos de luz que flotan despacio, como en las tarjetas de billetera de 21st.dev
    val flota = onda.animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = Suave), RepeatMode.Reverse), label = "f")
    val colores = remember { listOf(Color(0xFF1C5CAB), Color(0xFF2A78D6), Color(0xFF1BAF7A).copy(alpha = 0.9f)) }
    // El valor animado se lee solo al dibujar (drawBehind): se repinta el fondo sin recomponer la tarjeta (ahorra batería)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).drawBehind {
        val d = desplaz.value
        val f = flota.value
        drawRect(Brush.linearGradient(colores, start = Offset(d - 300f, 0f), end = Offset(d + 900f, 700f)))
        drawCircle(Color.White.copy(alpha = 0.10f), radius = size.width * 0.42f,
            center = Offset(size.width * (0.95f - 0.08f * f), size.height * (0.05f + 0.10f * f)))
        drawCircle(Color.White.copy(alpha = 0.07f), radius = size.width * 0.28f,
            center = Offset(size.width * (0.70f + 0.10f * f), size.height * (1.02f - 0.08f * f)))
    }.padding(20.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Gastado en ${nombreMes(mes).lowercase(esCL)}", color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                // Ojo: oculta o muestra los montos de Inicio
                val (fuenteOjo, reboteOjo) = rememberRebote()
                Box(Modifier.then(reboteOjo).size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f))
                    .clickable(interactionSource = fuenteOjo, indication = androidx.compose.foundation.LocalIndication.current,
                        onClickLabel = if (oculto) "Mostrar montos" else "Ocultar montos", onClick = alternarOculto),
                    contentAlignment = Alignment.Center) {
                    androidx.compose.animation.Crossfade(oculto, label = "ojo") { o -> Text(if (o) "🙈" else "👀", fontSize = 16.sp) }
                }
            }
            // El total "cuenta" desde 0 al abrir y desde el valor anterior al cambiar de mes
            MontoOcultable(clp(montoAnimado(r.total)), oculto, color = Color.White, estilo = MaterialTheme.typography.displaySmall)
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
                if (r.proyeccionCierre > r.total && !oculto) Etiqueta("Proyección ${clp(r.proyeccionCierre)}")
                r.cantidadTransferencias?.takeIf { it > 0 }?.let {
                    Etiqueta("💸 $it ${if (it == 1) "transferencia" else "transferencias"}")
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.14f)).padding(12.dp)) {
                MiniDato("Recibido", if (oculto) "••••" else "+" + clp(montoAnimado(r.totalIngresos ?: 0.0, retrasoMs = 150)), Modifier.weight(1f))
                // Antes "Neto del mes" (recibido − gastado): parecía plata disponible y no lo es. El saldo real está abajo.
                MiniDato("Gastado", if (oculto) "••••" else clp(montoAnimado(r.total, retrasoMs = 150)), Modifier.weight(1f))
                MiniDato("Compras", "${r.cantidadCompras ?: r.cantidadTransacciones}", Modifier.weight(1f))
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
    ) { o -> Text(if (o) "$ ••••••" else texto, color = color, style = estilo, fontWeight = peso) }
}

@Composable
private fun Etiqueta(texto: String) {
    Text(texto, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.18f))
            .padding(horizontal = 10.dp, vertical = 4.dp))
}

@Composable
private fun MiniDato(titulo: String, valor: String, modifier: Modifier) {
    Column(modifier) {
        Text(titulo, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
        Text(valor, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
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
    val (fuente, rebote) = rememberRebote()
    Card(onClick = {}, interactionSource = fuente,
        shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = cs.surface, contentColor = cs.onSurface),
        modifier = Modifier.fillMaxWidth().then(rebote).animateContentSize()) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(5.dp).fillMaxHeight().background(acento))
            Row(Modifier.padding(16.dp)) {
                Text(emojiRecomendacion(r.tipo), fontSize = 24.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    if (r.tipo == "EDUCACION") {
                        Text("CONSEJO FINANCIERO DEL DÍA", style = MaterialTheme.typography.labelSmall, color = acento,
                            fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                        Spacer(Modifier.height(2.dp))
                    }
                    Text(sinCortes(r.titulo), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                    Text(sinCortes(r.mensaje), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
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

@Composable
private fun FilaCategoria(c: GastoCategoria, indice: Int, onClick: () -> Unit) {
    val excedido = c.presupuesto != null && c.total > c.presupuesto
    // Con presupuesto, la barra es "cuánto del presupuesto usaste" (antes era el % del total, y una categoría
    // excedida se veía verde y casi vacía). Sin presupuesto, sigue siendo su parte del gasto total.
    val usoPresupuesto = c.presupuesto?.takeIf { it > 0 }?.let { c.total / it }
    val color = when {
        usoPresupuesto == null -> colorCategoria(c.categoria)
        usoPresupuesto > 1 -> MaterialTheme.colorScheme.error
        usoPresupuesto >= 0.8 -> colorAviso
        else -> colorIngreso
    }
    val (fuente, rebote) = rememberRebote()
    Row(Modifier.then(rebote).clip(RoundedCornerShape(12.dp)).clickable(interactionSource = fuente, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically) {
        BurbujaEmoji(emojiCategoria(c.categoria), colorCategoria(c.categoria))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(c.categoria, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(clp(c.total), fontWeight = FontWeight.SemiBold,
                    color = if (excedido) MaterialTheme.colorScheme.error else Color.Unspecified)
            }
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)) {
                // Crece desde 0 al aparecer, una fila tras otra; si cambia el monto, se ajusta suave
                val meta by animateFloatAsState((usoPresupuesto ?: (c.porcentaje / 100)).toFloat().coerceIn(0.02f, 1f),
                    tween(700, easing = Suave), label = "barra")
                val entrada = rememberProgresoEscalonado(c.categoria, indice)
                Box(Modifier.fillMaxWidth((meta * entrada).coerceAtLeast(0.001f)).fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp)).background(color))
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "${Math.round(c.porcentaje)}% · ${c.cantidad} ${unidad(c.categoria, c.cantidad)}" +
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PantallaMovimientos(estado: EstadoUi, recategorizar: (Long, String) -> Unit, corregirMonto: (Long, Double) -> Unit,
                                borrar: (Long) -> Unit, avisar: (String) -> Unit) {
    var confirmandoBorrar by remember { mutableStateOf<Transaccion?>(null) }
    var editando by remember { mutableStateOf<Transaccion?>(null) }
    var busqueda by rememberSaveable { mutableStateOf("") }
    var filtro by rememberSaveable { mutableStateOf<String?>(null) }
    val puedeCorregir by cl.gastos.app.data.Preferencias.corregirMontos.collectAsStateWithLifecycle()
    val zona = ZoneId.systemDefault()
    val hora = DateTimeFormatter.ofPattern("HH:mm", esCL)
    val diaFmt = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", esCL)

    if (estado.transacciones.isEmpty()) {
        EstadoVacio("🧾", "Sin movimientos", "Cuando llegue una notificación de compra o transferencia aparecerá aquí.")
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
                placeholder = { Text("Buscar comercio, persona o categoría") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (busqueda.isNotEmpty()) IconButton(onClick = { busqueda = "" }) { Icon(Icons.Filled.Close, "Borrar") } },
                shape = RoundedCornerShape(24.dp),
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
        item(key = "exportar") { BotonExportarCsv(estado.transacciones, estado.mes, avisar) }
        item(key = "leyenda") {
            Text("Cada color es una categoría (los mismos de Gráficos). En verde, la plata que entra.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp))
        }
        if (porDia.isEmpty()) item(key = "nada") {
            Text("No hay movimientos con ese filtro.", color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp))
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
                val totalDia = lista.filter { it.esGasto && it.moneda == "CLP" }.sumOf { it.monto }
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
                Card(Modifier.fillMaxWidth().entradaEscalonada(orden), shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                  Column(Modifier.padding(6.dp)) {
                    lista.forEachIndexed { i, t ->
                        // El color dice la categoría (igual que en Gráficos e Inicio); verde = plata que entra
                        val cc = if (t.esIngreso) colorIngreso else colorCategoria(t.categoria)
                        val tocable = !((t.esIngreso || t.esPagoTarjeta) && !t.esManual)
                        val (fuente, rebote) = rememberRebote()
                        Row(
                            Modifier.fillMaxWidth().then(rebote).clip(RoundedCornerShape(14.dp))
                                .then(if (!tocable) Modifier else Modifier.clickable(interactionSource = fuente,
                                    indication = androidx.compose.foundation.LocalIndication.current) { editando = t })
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BurbujaEmoji(emojiCategoria(t.categoria), cc, 42, intensidad = 0.24f)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(t.nombreVisible, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val h = runCatching { OffsetDateTime.parse(t.fecha).atZoneSameInstant(zona).format(hora) }.getOrDefault("")
                                Text(buildAnnotatedString {
                                    append(if (t.esManual) "✍️ $h · " else "$h · ")
                                    withStyle(SpanStyle(color = cc)) { append("● ") }
                                    append(if (t.esPagoTarjeta) "Pago de tarjeta · no cuenta como gasto" else t.categoria ?: "Otros")
                                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            val monto = if (t.moneda == "CLP") clp(t.monto) else "${t.moneda} ${"%.2f".format(esCL, t.monto)}"
                            Text(if (t.esIngreso) "+$monto" else monto, fontWeight = FontWeight.SemiBold,
                                color = when {
                                    t.esIngreso -> colorIngreso
                                    t.esPagoTarjeta -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> Color.Unspecified
                                })
                        }
                    }
                  }
                }
            }
        }
        item { Text((if (puedeCorregir) "Toca un movimiento para cambiar su categoría o corregir su monto."
            else "Toca una compra para cambiar su categoría.") + " Los marcados con ✍️ los agregaste a mano y se pueden borrar.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)) }
        item { Spacer(Modifier.height(80.dp)) }   // espacio para el botón "Agregar"
    }

    confirmandoBorrar?.let { t ->
        AlertDialog(
            onDismissRequest = { confirmandoBorrar = null },
            title = { Text("¿Borrar \"${t.nombreVisible}\"?") },
            text = { Text("Lo agregaste a mano. Se borra de Lukas y tu saldo se ajusta.") },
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
                    if (t.esManual) item {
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
                    supportingText = { if (monto != null) Text(clp(monto.toDouble()) + " al mes") },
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

@Composable
private fun TarjetaSaldo(saldo: Saldo?, oculto: Boolean, ajustar: () -> Unit) {
    Tarjeta {
        if (saldo == null || !saldo.configurado || saldo.saldo == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🏦", fontSize = 26.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("¿Cuánto tienes en tu cuenta?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("Ingresa tu saldo real una vez y Lukas lo mantendrá al día con cada compra y transferencia.",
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                BurbujaEmoji("🏦", cs.primary, 44)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Saldo disponible · desde el $desde", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    MontoOcultable(clp(montoAnimado(saldo.saldo, 1000, retrasoMs = 250)), oculto,
                        color = if (saldo.saldo < 0) cs.error else cs.onSurface,
                        estilo = MaterialTheme.typography.headlineSmall, peso = FontWeight.Bold)
                }
                FilledTonalButton(onClick = ajustar, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Ajustar") }
            }
            // Barra: cuánto de lo que entró ya salió (verde si queda bastante, naranja/rojo si se acaba)
            if (saldo.ingresos > 0) {
                val uso = (saldo.gastos / saldo.ingresos).toFloat().coerceIn(0f, 1f)
                val entrada = rememberProgresoEntrada("saldo")
                val color = when {
                    uso >= 0.9f -> cs.error
                    uso >= 0.7f -> colorAviso
                    else -> colorIngreso
                }
                Spacer(Modifier.height(14.dp))
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(cs.surfaceVariant)) {
                    Box(Modifier.fillMaxWidth((uso * entrada).coerceAtLeast(0.001f)).fillMaxHeight()
                        .clip(RoundedCornerShape(4.dp)).background(color))
                }
                Spacer(Modifier.height(6.dp))
                Row {
                    Text(if (oculto) "Recibido ••••" else "+${clp(saldo.ingresos)} recibido", Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall, color = colorIngreso)
                    Text(if (oculto) "Gastado ••••" else "−${clp(saldo.gastos)} gastado",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            } else {
                Text(sinCortes("−${clp(saldo.gastos)} gastado"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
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
        title = { Text("Tu saldo real") },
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
                    supportingText = { if (monto != null) Text(clp(monto.toDouble())) },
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
