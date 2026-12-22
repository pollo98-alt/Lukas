package cl.gastos.app.ui

import cl.gastos.app.data.Recomendacion
import cl.gastos.app.data.ResumenMes
import java.time.LocalDate

/**
 * Consejos financieros generales (educativos, sin recomendar productos ni inversiones). Se muestra uno distinto
 * cada día junto al consejo personalizado más importante. Los que tienen `categoria` solo salen si gastas en ella.
 */
private data class ConsejoGeneral(val titulo: String, val mensaje: String, val categoria: String? = null)

private val CONSEJOS = listOf(
    ConsejoGeneral("Regla 50/30/20",
        "Usa el 50% de lo que ganas en lo necesario, el 30% en gustos y el 20% en ahorro. Si el 20% no te alcanza, parte con un 5%."),
    ConsejoGeneral("Págate a ti primero",
        "Apenas recibas tu sueldo, aparta un monto fijo para ahorrar. Lo que no ves en la cuenta, no lo gastas."),
    ConsejoGeneral("Fondo de emergencia",
        "Junta de a poco el equivalente a 3 meses de gastos esenciales. Te evita endeudarte ante un imprevisto."),
    ConsejoGeneral("La regla de las 24 horas",
        "Antes de una compra que no tenías planeada, espera un día. Muchas veces las ganas se pasan solas."),
    ConsejoGeneral("Paga el total de la tarjeta",
        "Pagar solo el mínimo de la tarjeta de crédito genera intereses altos. Si puedes, paga el total cada mes."),
    ConsejoGeneral("Ojo con las cuotas",
        "Las cuotas \"sin interés\" igual comprometen tus próximos sueldos. Suma todas tus cuotas antes de comprar otra cosa."),
    ConsejoGeneral("Revisa tus suscripciones",
        "Una vez al mes revisa qué suscripciones usas de verdad. Pausar una sola ya es ahorro todos los meses.", "Suscripciones"),
    ConsejoGeneral("Con lista al supermercado",
        "Ir al supermercado con una lista (y sin hambre) reduce las compras por impulso.", "Supermercado"),
    ConsejoGeneral("Cocina en lote",
        "Cocinar para 2 o 3 días de una vez sale mucho más barato que pedir delivery seguido.", "Comida y delivery"),
    ConsejoGeneral("Gastos hormiga",
        "Un café o un snack diario parecen poco, pero juntos pueden ser miles de pesos al mes. Anótalos una semana."),
)

private fun comoRecomendacion(c: ConsejoGeneral) =
    Recomendacion(tipo = "EDUCACION", nivel = "baja", titulo = c.titulo, mensaje = c.mensaje, ahorroPotencialMensual = 0.0)

/**
 * Siempre 2 consejos: el personalizado más importante (si hay) + el consejo financiero del día.
 * Sin consejos personalizados, 2 consejos del día. No repite el tema de un consejo personalizado.
 */
fun dosConsejos(personalizados: List<Recomendacion>, r: ResumenMes?, hoy: LocalDate = LocalDate.now()): List<Recomendacion> {
    val categorias = r?.porCategoria.orEmpty().map { it.categoria }.toSet()
    val tiposPersonalizados = personalizados.map { it.tipo }.toSet()
    val candidatos = CONSEJOS.filter { c ->
        (c.categoria == null || c.categoria in categorias) &&
            !(c.categoria == "Suscripciones" && "SUSCRIPCION" in tiposPersonalizados) &&
            !(c.titulo == "Gastos hormiga" && "HORMIGA" in tiposPersonalizados)
    }
    val inicio = hoy.dayOfYear % candidatos.size   // cambia cada día
    val delDia = List(candidatos.size) { candidatos[(inicio + it) % candidatos.size] }.map(::comoRecomendacion)
    return (personalizados.take(1) + delDia).take(2)
}
