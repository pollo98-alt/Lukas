package cl.gastos.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import cl.gastos.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Última versión publicada (GET /api/app/version). Se publica con database/migraciones/015 + el APK en Supabase. */
data class VersionApp(val versionCode: Int, val versionName: String, val url: String, val sha256: String, val notas: String?)

/**
 * La app se actualiza sola: pregunta al backend por la última versión, descarga el APK y abre el instalador de Android
 * (el usuario solo toca "Instalar"). Seguridad: solo descarga desde el bucket "app" de Supabase, comprueba el SHA-256
 * publicado y que el APK sea de esta misma app y más nuevo; además Android rechaza un APK firmado con otra llave.
 */
object Actualizador {
    private val URL_PERMITIDA = Regex("""^https://[a-z0-9]+\.supabase\.co/storage/v1/object/public/app/[A-Za-z0-9._-]+\.apk$""")
    private val SHA256 = Regex("^[0-9a-f]{64}$")

    /** ¿Esta versión publicada sirve para actualizar la instalada? (pública para los tests) */
    fun esValida(v: VersionApp?, instalada: Int = BuildConfig.VERSION_CODE): Boolean =
        v != null && v.versionCode > instalada && URL_PERMITIDA.matches(v.url) && SHA256.matches(v.sha256)

    /** La versión nueva, o null si no hay (o si falla la consulta: no molesta al usuario por eso). */
    suspend fun buscar(): VersionApp? = try {
        ApiClient.api.versionApp().body()?.takeIf { esValida(it) }
    } catch (e: Exception) {
        null
    }

    private fun archivo(ctx: Context) = File(File(ctx.cacheDir, "actualizacion").apply { mkdirs() }, "Lukas.apk")

    /** Descarga el APK comprobando su huella SHA-256. progreso: 0..1 (o -1 si el tamaño no se conoce). */
    suspend fun descargar(ctx: Context, v: VersionApp, progreso: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        if (!esValida(v)) throw IOException("Versión inválida")
        val destino = archivo(ctx)
        val sha = MessageDigest.getInstance("SHA-256")
        Red.http.newCall(Request.Builder().url(v.url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("No se pudo descargar (${r.code})")
            val cuerpo = r.body
            val total = cuerpo.contentLength()
            var leidos = 0L
            cuerpo.byteStream().use { entrada ->
                destino.outputStream().use { salida ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = entrada.read(buf)
                        if (n < 0) break
                        salida.write(buf, 0, n)
                        sha.update(buf, 0, n)
                        leidos += n
                        progreso(if (total > 0) leidos.toFloat() / total else -1f)
                    }
                }
            }
        }
        val huella = sha.digest().joinToString("") { "%02x".format(it) }
        if (huella != v.sha256) { destino.delete(); throw IOException("El archivo descargado no coincide con el publicado") }
        val info = ctx.packageManager.getPackageArchiveInfo(destino.path, 0)
        @Suppress("DEPRECATION")
        val codigo = info?.longVersionCode ?: 0L
        if (info?.packageName != ctx.packageName || codigo <= BuildConfig.VERSION_CODE) {
            destino.delete(); throw IOException("El archivo descargado no es una versión nueva de Lukas")
        }
        destino
    }

    /** ¿Ya diste permiso para que Lukas instale apps? (Android lo pide una vez) */
    fun puedeInstalar(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    /** Abre el ajuste de Android "Instalar apps desconocidas" para Lukas. */
    fun pedirPermiso(ctx: Context) {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Abre el instalador de Android con el APK descargado. */
    fun instalar(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.archivos", apk)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
