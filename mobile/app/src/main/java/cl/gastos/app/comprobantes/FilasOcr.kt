package cl.gastos.app.comprobantes

/** Una línea de texto reconocida en la imagen, con su posición (píxeles). */
data class LineaOcr(val texto: String, val arriba: Int, val abajo: Int, val izquierda: Int)

/**
 * El comprobante tiene dos columnas ("Destinatario" a la izquierda, "javier alvarez" a la derecha). El OCR
 * entrega cada columna por separado, así que se reconstruyen las filas por su altura y se unen con " | ":
 * "Destinatario | javier alvarez". Así n8n puede leer cada dato junto a su etiqueta.
 */
object FilasOcr {
    fun ordenar(lineas: List<LineaOcr>): String {
        val filas = mutableListOf<MutableList<LineaOcr>>()
        for (l in lineas.filter { it.texto.isNotBlank() }.sortedBy { (it.arriba + it.abajo) / 2 }) {
            val centro = (l.arriba + l.abajo) / 2
            val fila = filas.lastOrNull()
            // Misma fila si su centro cae dentro de la altura de la fila anterior
            if (fila != null && centro in fila.minOf { it.arriba }..fila.maxOf { it.abajo }) fila.add(l)
            else filas.add(mutableListOf(l))
        }
        return filas.joinToString("\n") { f -> f.sortedBy { it.izquierda }.joinToString(" | ") { it.texto.trim() } }
    }
}
