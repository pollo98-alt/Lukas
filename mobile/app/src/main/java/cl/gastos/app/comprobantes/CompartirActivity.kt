package cl.gastos.app.comprobantes

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import cl.gastos.app.notificaciones.AlmacenCapturas
import cl.gastos.app.notificaciones.Captura
import cl.gastos.app.notificaciones.EnvioWorker
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.time.OffsetDateTime

/**
 * Recibe el comprobante de transferencia que se comparte desde la app del banco (Compartir → Lukas), como
 * imagen o como PDF (BCI y otros bancos lo entregan en PDF: se dibuja la primera página como imagen).
 * Lee el texto EN EL TELÉFONO (ML Kit): el comprobante nunca sale del teléfono, solo el texto.
 * El texto entra a la misma cola que las notificaciones (reintentos, pestaña Capturas, aviso al guardarse).
 */
class CompartirActivity : ComponentActivity() {

    companion object {
        const val PAQUETE = "comprobante"
        private const val MAX_BYTES = 15L * 1024 * 1024
        private const val TIPO_PDF = "application/pdf"
        private const val MAX_PAGINAS = 2   // un comprobante cabe en 1 página; 2 por si el banco lo corta
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = imagenCompartida(intent)
        if (uri == null) { avisar("No recibí ninguna imagen ni PDF"); finish(); return }
        avisar("Leyendo comprobante…")
        lifecycleScope.launch {
            val mensaje = runCatching { procesar(uri) }.getOrElse { e ->
                // Solo el tipo y mensaje del error (nunca el contenido del comprobante)
                Log.w("CompartirComprobante", "No se pudo leer: ${e.javaClass.simpleName}: ${e.message}")
                if (e.message?.contains("download", ignoreCase = true) == true)
                    "Se está descargando el lector de texto. Intenta de nuevo en un minuto"
                else "No pude leer el comprobante (${e.javaClass.simpleName}: ${e.message?.take(80)})"
            }
            avisar(mensaje)
            finish()
        }
    }

    private fun imagenCompartida(i: Intent): Uri? {
        if (i.action != Intent.ACTION_SEND || !(i.type?.startsWith("image/") == true || i.type == TIPO_PDF)) return null
        return if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
    }

    private suspend fun procesar(uri: Uri): String = withContext(Dispatchers.IO) {
        val tamano = contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1
        if (tamano > MAX_BYTES) return@withContext "El comprobante es demasiado grande"

        val imagenes = if (intent.type == TIPO_PDF) paginasPdf(uri) else listOf(InputImage.fromFilePath(this@CompartirActivity, uri))
        if (imagenes.isEmpty()) return@withContext "No pude abrir el PDF"
        val lector = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val texto = try {
            imagenes.joinToString("\n") { imagen ->
                val resultado = Tasks.await(lector.process(imagen))
                FilasOcr.ordenar(resultado.textBlocks.flatMap { b -> b.lines }.mapNotNull { l ->
                    l.boundingBox?.let { LineaOcr(l.text, it.top, it.bottom, it.left) }
                })
            }
        } finally { lector.close() }
        if (!Regex("transferencia|transferiste", RegexOption.IGNORE_CASE).containsMatchIn(texto)) {
            return@withContext "No parece un comprobante de transferencia"
        }

        val captura = Captura(
            id = "comp:" + sha256(texto).take(32),
            paquete = PAQUETE,
            titulo = "Comprobante de transferencia",
            texto = texto,
            recibidaEn = OffsetDateTime.now().toString(),
        )
        if (!AlmacenCapturas.agregar(this@CompartirActivity, captura)) return@withContext "Ese comprobante ya lo habías compartido"
        EnvioWorker.programar(this@CompartirActivity)
        "Comprobante recibido: lo verás en Capturas"
    }

    /**
     * Dibuja las primeras páginas del PDF como imágenes (fondo blanco: el PDF es transparente y el texto
     * negro sobre negro no se leería). 1400 px de ancho bastan para leer bien el texto del comprobante.
     */
    private fun paginasPdf(uri: Uri): List<InputImage> {
        val descriptor = contentResolver.openFileDescriptor(uri, "r") ?: return emptyList()
        return descriptor.use { fd ->
            android.graphics.pdf.PdfRenderer(fd).use { pdf ->
                (0 until minOf(pdf.pageCount, MAX_PAGINAS)).map { i ->
                    pdf.openPage(i).use { pagina ->
                        // 1400 px de ancho; si la página es muy alta se achica entera (sin deformar el texto)
                        // para no pasar de 3000 px de alto (~17 MB de memoria)
                        val escala = minOf(1400f / pagina.width, 3000f / pagina.height)
                        val ancho = (pagina.width * escala).toInt().coerceAtLeast(1)
                        val alto = (pagina.height * escala).toInt().coerceAtLeast(1)
                        val bmp = android.graphics.Bitmap.createBitmap(ancho, alto, android.graphics.Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        pagina.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        InputImage.fromBitmap(bmp, 0)
                    }
                }
            }
        }
    }

    private fun avisar(texto: String) = Toast.makeText(this, texto, Toast.LENGTH_LONG).show()

    private fun sha256(s: String) =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
