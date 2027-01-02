package cl.gastos.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.gastos.app.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.YearMonth

data class Mensaje(val rol: String, val texto: String, val error: Boolean = false)   // rol: "usuario" | "ia"

data class EstadoUi(
    val mes: YearMonth = YearMonth.now(),
    val cargando: Boolean = false,
    val error: String? = null,
    val sesionCerrada: Boolean = false,              // el error es que hay que entrar de nuevo
    val resumen: ResumenMes? = null,
    val recomendaciones: List<Recomendacion> = emptyList(),
    val transacciones: List<Transaccion> = emptyList(),
    val categorias: List<Categoria> = emptyList(),
    val historial: List<HistorialMes> = emptyList(),
    val saldo: Saldo? = null,
    val chat: List<Mensaje> = emptyList(),          // la conversación abierta
    val pensando: Boolean = false,
    val chatActivo: Int = 0,                         // 0 o 1 (se guardan como máximo Chats.MAXIMO)
    val titulosChats: List<String?> = List(Chats.MAXIMO) { null },   // primera pregunta de cada chat (null = vacío)
    val ultimaRespuestaNueva: Int = -1,              // índice de la respuesta recién llegada (se "escribe" animada)
    val mensaje: String? = null,                     // aviso corto en pantalla (movimiento agregado, errores de acciones)
    val actualizado: java.time.LocalTime? = null,    // última vez que se trajeron los datos del servidor
    val cobros: List<CobroFijo> = emptyList(),       // cobros que se repiten cada mes (próximos primero)
)

/** Si el chat termina en una pregunta y su error: el chat sin ese intento y la pregunta. Si no, null. */
fun sinIntentoFallido(chat: List<Mensaje>): Pair<List<Mensaje>, String>? {
    val error = chat.lastOrNull()?.takeIf { it.error } ?: return null
    val pregunta = chat.getOrNull(chat.lastIndex - 1)?.takeIf { it.rol == "usuario" } ?: return null
    return chat.filterNot { it === error || it === pregunta } to pregunta.texto
}

class GastosViewModel : ViewModel() {

    // Se crea al primer uso y dentro del try: si la configuración está mal, se muestra el error en vez de cerrarse
    // En la versión demo (capturas y videos) los datos son inventados y no se usa internet
    private val api: GastosApi by lazy { if (cl.gastos.app.BuildConfig.DEMO) ApiDemo else ApiClient.api }

    private val _estado = MutableStateFlow(EstadoUi())
    val estado: StateFlow<EstadoUi> = _estado

    /** Las conversaciones guardadas en el teléfono (máximo Chats.MAXIMO). */
    private val chats: MutableList<List<Mensaje>> = MutableList(Chats.MAXIMO) { emptyList() }

    private var sesion = Sesion.cambios.value

    init { empezar() }

    private fun empezar() {
        val g = Chats.leer()
        g.chats.forEachIndexed { i, lista -> chats[i] = lista.map { Mensaje(it.rol, it.texto) } }
        _estado.value = EstadoUi(chatActivo = g.activo, chat = chats[g.activo], titulosChats = titulos())
        // Sin sesión no hay nada que pedir (antes quedaba un error que se alcanzaba a ver justo al entrar)
        if (cl.gastos.app.BuildConfig.DEMO || Credenciales.actuales() != null) cargar()
    }

    /** Alguien entró o salió: parte de cero, sin nada de la persona anterior en pantalla ni en camino. false = ya se sabía. */
    fun alCambiarSesion(n: Int): Boolean {
        if (n == sesion) return false
        sesion = n
        viewModelScope.coroutineContext.cancelChildren()
        cobrosCalculados = null
        empezar()
        return true
    }

    private fun titulos(): List<String?> = chats.map { lista -> lista.firstOrNull { it.rol == "usuario" }?.texto }

    /** Guarda en el teléfono (sin los mensajes de error, que no sirven de contexto). */
    private fun guardarChats() {
        Chats.guardar(Chats.Guardado(_estado.value.chatActivo,
            chats.map { lista -> lista.filter { !it.error }.map { Chats.MensajeGuardado(it.rol, it.texto) } }))
    }

    fun cambiarMes(delta: Long) {
        _estado.update { it.copy(mes = it.mes.plusMonths(delta)) }
        cargar()
    }

    /** La carga en curso: al pedir otra (p. ej. al cambiar de mes rápido) se cancela la anterior. */
    private var carga: kotlinx.coroutines.Job? = null

    fun cargar() {
        val mes = _estado.value.mes.toString()
        _estado.update { it.copy(cargando = true, error = null) }
        carga?.cancel()
        carga = viewModelScope.launch {
            try {
                // coroutineScope hace que un error de cualquier consulta llegue al catch.
                // Antes los async fallaban fuera del try y la app se cerraba cuando el servidor no respondía.
                coroutineScope {
                    val r = async { api.resumen(mes) }
                    val rec = async { api.recomendaciones(mes) }
                    val tx = async { api.transacciones(mes) }
                    val hist = async { api.historial(mes, 6) }
                    val cats = async { _estado.value.categorias.ifEmpty { api.categorias() } }
                    // El saldo no debe impedir ver el resto si falla
                    val saldo = async { runCatching { api.saldo() }.getOrNull() }
                    val resumen = r.await(); val recs = rec.await(); val txs = tx.await()
                    val historial = hist.await(); val categorias = cats.await(); val s = saldo.await()
                    // Una respuesta de otro mes (el usuario ya se movió) no debe pisar los datos que se ven
                    if (_estado.value.mes.toString() != mes) return@coroutineScope
                    // Solo se tocan los datos: el chat (y en qué conversación estás) se mantiene tal cual
                    _estado.update {
                        it.copy(cargando = false, resumen = resumen, recomendaciones = recs, transacciones = txs,
                            historial = historial, categorias = categorias, saldo = s, actualizado = java.time.LocalTime.now())
                    }
                    actualizarWidget()
                    cargarCobros()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _estado.update {
                    if (it.resumen?.mes == mes) {
                        // Ya hay datos de este mes en pantalla: se mantienen y se avisa (antes el error no se veía)
                        it.copy(cargando = false, mensaje = "No se pudo actualizar: ${describir(e)}")
                    } else {
                        // Otro mes: no mostrar los datos del mes anterior bajo el título del nuevo
                        it.copy(cargando = false, error = describir(e), sesionCerrada = Sesion.cerrada(e), resumen = null, recomendaciones = emptyList(),
                            transacciones = emptyList())
                    }
                }
            }
        }
    }

    fun recategorizar(id: Long, categoria: String) {
        viewModelScope.launch {
            try {
                val comercio = _estado.value.transacciones.firstOrNull { it.id == id }?.let { it.nombre ?: it.comercio }
                val r = api.cambiarCategoria(id, CambioCategoria(categoria))
                _estado.update { it.copy(mensaje = mensajeAprendizaje(comercio, r)) }
                cargar()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _estado.update { it.copy(mensaje = "No se pudo cambiar la categoría: ${describir(e)}") }
            }
        }
    }

    /** Ajusta el saldo al monto real de tu cuenta (desde ahora). */
    fun fijarSaldo(monto: Double) {
        viewModelScope.launch {
            try {
                val s = api.fijarSaldo(CambioSaldo(monto))
                _estado.update { it.copy(saldo = s) }
                actualizarWidget()   // antes el widget mostraba el saldo viejo hasta la próxima carga
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _estado.update { it.copy(mensaje = "No se pudo guardar el saldo: ${describir(e)}") }
            }
        }
    }

    /** Corrige el monto de un movimiento (solo si está activado en Ajustes). */
    fun corregirMonto(id: Long, monto: Double) {
        viewModelScope.launch {
            try {
                api.corregirMonto(id, CambioMonto(monto))
                cargar()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _estado.update { it.copy(mensaje = "No se pudo corregir el monto: ${describir(e)}") }
            }
        }
    }

    /** Agrega un movimiento a mano (efectivo, transferencias que no avisan). fecha null = ahora. */
    fun agregarMovimiento(tipo: String, monto: Long, descripcion: String, categoria: String?, fecha: java.time.OffsetDateTime?) {
        viewModelScope.launch {
            try {
                api.agregarMovimiento(NuevoMovimiento(tipo, monto, descripcion.trim(), categoria, fecha?.toString()))
                _estado.update { it.copy(mensaje = if (tipo == "ingreso") "Ingreso agregado" else "Gasto agregado") }
                cargar()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _estado.update { it.copy(mensaje = "No se pudo agregar: ${describir(e)}") }
            }
        }
    }

    /** Borra un movimiento (compra anulada, repetida o mal leída). */
    fun borrarMovimiento(id: Long) {
        viewModelScope.launch {
            try {
                api.borrarMovimiento(id)
                _estado.update { it.copy(mensaje = "Movimiento borrado") }
                cargar()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _estado.update { it.copy(mensaje = "No se pudo borrar: ${describir(e)}") }
            }
        }
    }

    /** Acción sobre un movimiento: la hace, avisa y recarga. Si falla, dice por qué. */
    private fun accion(listo: String, falla: String, hacer: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                hacer()
                _estado.update { it.copy(mensaje = listo) }
                cargar()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _estado.update { it.copy(mensaje = "$falla: ${describir(e)}") }
            }
        }
    }

    /** "¿Es la misma compra?" */
    fun resolverDuplicado(id: Long, misma: Boolean) = accion(
        if (misma) "Listo: cuenta una sola vez" else "Listo: quedan como dos compras", "No se pudo guardar tu respuesta",
    ) { api.resolverDuplicado(id, RespuestaDuplicado(misma)) }

    /** Deshace una unión: eran dos compras distintas. */
    fun separar(id: Long) = accion("Listo: ahora son dos movimientos", "No se pudo separar") { api.separar(id) }

    /** Traspaso entre cuentas propias, devolución, o volver a como estaba. */
    fun cambiarTipo(id: Long, tipo: String) = accion(
        when (tipo) {
            "traspaso" -> "Marcado como traspaso: no es gasto ni ingreso"
            "reembolso" -> "Marcado como devolución"
            "ingreso" -> "Marcado como ingreso"
            else -> "Marcado como gasto"
        }, "No se pudo cambiar",
    ) { api.cambiarTipo(id, CambioTipo(tipo)) }

    fun avisar(texto: String) = _estado.update { it.copy(mensaje = texto) }
    fun mensajeMostrado() = _estado.update { it.copy(mensaje = null) }

    /** Guarda saldo y gasto del mes para el widget de la pantalla de inicio (y lo redibuja). */
    private fun actualizarWidget() {
        val e = _estado.value
        if (e.mes != java.time.YearMonth.now()) return
        cl.gastos.app.widget.WidgetSaldo.guardar(e.saldo?.saldo, e.resumen?.total, e.mes)
    }

    /** Cobros que se repiten cada mes: se calculan con los movimientos de los últimos 4 meses. */
    private var cobrosCalculados: java.time.LocalDate? = null

    private fun cargarCobros() {
        // Una vez al día basta (antes, sin cobros detectados, se repetían 4 consultas en cada actualización)
        if (cobrosCalculados == java.time.LocalDate.now()) return
        cobrosCalculados = java.time.LocalDate.now()
        viewModelScope.launch {
            val hoy = java.time.YearMonth.now()
            val meses = (0L..3L).map { hoy.minusMonths(it) }
            val porMes = runCatching { meses.map { m -> m to api.transacciones(m.toString()) } }.getOrNull()
                ?: run { cobrosCalculados = null; return@launch }   // sin internet: se reintenta en la próxima carga
            _estado.update { it.copy(cobros = CobrosFijos.detectar(porMes.toMap(), java.time.LocalDate.now())) }
        }
    }

    /** monto null = quitar el presupuesto de la categoría. */
    fun cambiarPresupuesto(categoria: String, monto: Double?) {
        viewModelScope.launch {
            try {
                api.cambiarPresupuesto(categoria, CambioPresupuesto(monto))
                _estado.update { it.copy(categorias = emptyList()) }   // recargar presupuestos
                cargar()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _estado.update { it.copy(mensaje = "No se pudo guardar el presupuesto: ${describir(e)}") }
            }
        }
    }

    fun preguntar(texto: String) {
        val pregunta = texto.trim()
        if (pregunta.isEmpty() || _estado.value.pensando) return
        val i = _estado.value.chatActivo
        val previos = chats[i].filter { !it.error }.takeLast(10).map { ChatCliente.Turno(it.rol, it.texto) }
        chats[i] = chats[i] + Mensaje("usuario", pregunta)
        _estado.update { it.copy(chat = chats[i], pensando = true, titulosChats = titulos()) }
        guardarChats()
        viewModelScope.launch {
            val respuesta = try {
                Mensaje("ia", ChatCliente.preguntar(pregunta, previos))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Mensaje("ia", "No pude conectarme con el asistente: ${describir(e)}", error = true)
            }
            // La respuesta va al chat donde se hizo la pregunta (mientras piensa no se puede cambiar de chat)
            chats[i] = chats[i] + respuesta
            _estado.update {
                if (it.chatActivo == i) it.copy(chat = chats[i], pensando = false, ultimaRespuestaNueva = chats[i].lastIndex)
                else it.copy(pensando = false)
            }
            guardarChats()
        }
    }

    /** Tras un error: quita la pregunta y el error, y vuelve a preguntar lo mismo (sin repetirla en el chat). */
    fun reintentarPregunta() {
        val i = _estado.value.chatActivo
        if (_estado.value.pensando) return
        val (sinError, pregunta) = sinIntentoFallido(chats[i]) ?: return
        chats[i] = sinError
        preguntar(pregunta)
    }

    /** Vacía la conversación abierta (la otra se mantiene). */
    fun limpiarChat() {
        val i = _estado.value.chatActivo
        chats[i] = emptyList()
        _estado.update { it.copy(chat = emptyList(), titulosChats = titulos(), ultimaRespuestaNueva = -1) }
        guardarChats()
    }

    /** La respuesta nueva ya terminó de "escribirse": al volver a la pestaña se muestra completa. */
    fun respuestaEscrita() = _estado.update { it.copy(ultimaRespuestaNueva = -1) }

    /** Cambia a la otra conversación guardada. */
    fun cambiarChat(i: Int) {
        if (i !in chats.indices || _estado.value.pensando || i == _estado.value.chatActivo) return
        _estado.update { it.copy(chatActivo = i, chat = chats[i], ultimaRespuestaNueva = -1) }
        guardarChats()
    }

    private fun describir(e: Exception): String = when (e) {
        is SinCredencialesException -> "falta entrar a tu cuenta (Ajustes → Tu cuenta)"
        is java.net.UnknownHostException -> "no se encuentra el servidor (¿tienes internet?)"
        is java.net.SocketTimeoutException -> "el servidor tardó demasiado en responder"
        is retrofit2.HttpException -> when (e.code()) {
            401 -> "tu sesión venció o se abrió en otro teléfono (entra de nuevo en Ajustes → Tu cuenta)"
            429 -> "demasiados intentos fallidos; espera unos minutos"
            404 -> "no se encontró (quizás ya no existe)"
            409 -> "ya estaba registrado (llegó por otra vía)"
            else -> "el servidor respondió ${e.code()}"
        }
        else -> e.message ?: e.javaClass.simpleName
    }
}
