package cl.gastos.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.gastos.app.notificaciones.AlmacenCapturas
import cl.gastos.app.notificaciones.EnvioWorker
import cl.gastos.app.notificaciones.NotificacionListener

/** Si la app se cerró sola la vez anterior, muestra el error para poder copiarlo y enviarlo. */
@Composable
fun AvisoErrorAnterior() {
    val ctx = LocalContext.current
    val archivo = remember { cl.gastos.app.GastosApp.archivoError(ctx) }
    var texto by remember { mutableStateOf(runCatching { archivo.takeIf { it.exists() }?.readText() }.getOrNull()) }
    var verDetalle by remember { mutableStateOf(false) }
    val portapapeles = androidx.compose.ui.platform.LocalClipboardManager.current
    val t = texto ?: return
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(12.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("La app se cerró la última vez", fontWeight = FontWeight.Bold)
            Text("Copia el error y envíaselo a Claude para corregirlo.", style = MaterialTheme.typography.bodyMedium)
            if (verDetalle) {
                Text(t.take(1500), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { portapapeles.setText(androidx.compose.ui.text.AnnotatedString(t)) }) { Text("Copiar error") }
                TextButton(onClick = { verDetalle = !verDetalle }) { Text(if (verDetalle) "Ocultar" else "Ver") }
                TextButton(onClick = { archivo.delete(); texto = null }) { Text("Descartar") }
            }
        }
    }
}

/** Banner que aparece mientras la app no tenga "Acceso a notificaciones". */
@Composable
fun AvisoPermisoNotificaciones() {
    val ctx = LocalContext.current
    var concedido by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        concedido = ctx.packageName in NotificationManagerCompat.getEnabledListenerPackages(ctx)
        onPauseOrDispose { }
    }
    if (concedido || cl.gastos.app.BuildConfig.DEMO) return   // la demo no captura avisos: sin banner
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(12.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Activa el acceso a notificaciones", fontWeight = FontWeight.Bold)
            Text("Así la app puede leer los avisos de compra de Banco Falabella y Google Wallet y registrarlos automáticamente.",
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Abrir ajustes") }
        }
    }
}

/** Historial de notificaciones capturadas y su estado de envío a n8n. */
@Composable
fun PantallaCapturas() {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { AlmacenCapturas.iniciar(ctx) }
    val capturas by AlmacenCapturas.capturas.collectAsStateWithLifecycle()

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            val pend = capturas.count { it.estado == "pendiente" }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(if (pend > 0) "$pend pendientes de envío" else "Todo enviado",
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (pend > 0) TextButton(onClick = { EnvioWorker.programar(ctx) }) { Text("Reintentar") }
            }
        }
        item {
            Text("Aquí ves cada aviso del banco y comprobante que llegó a Lukas, y si quedó registrado.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (capturas.isEmpty()) {
            item { Text("Todavía no llega ningún aviso de compra.") }
        }
        itemsIndexed(capturas, key = { _, it -> it.id }) { i, c ->
            val cs = MaterialTheme.colorScheme
            val (emoji, etiqueta, fondoEtiqueta) = when (c.estado) {
                "guardada" -> Triple("✅", "Guardada", cs.secondaryContainer)
                "descartada" -> Triple("🚫", "No se registró", cs.surfaceVariant)
                else -> Triple("⏳", "Pendiente", cs.tertiaryContainer)
            }
            val app = when (c.paquete) {
                NotificacionListener.BANCO_FALABELLA -> "Banco Falabella"
                NotificacionListener.GOOGLE_WALLET -> "Google Wallet"
                cl.gastos.app.comprobantes.CompartirActivity.PAQUETE -> "Comprobante compartido"
                else -> c.paquete
            }
            Tarjeta(Modifier.animateItem().entradaEscalonada(i)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(emoji, fontSize = 22.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.titulo.ifBlank { app }, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text("$app · ${fechaCorta(c.recibidaEn)}",
                            style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                    }
                    Text(etiqueta, style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                            .background(fondoEtiqueta).padding(horizontal = 10.dp, vertical = 4.dp))
                }
                Spacer(Modifier.height(8.dp))
                // El texto completo (con números de cuenta) solo al tocar: la lista queda corta y legible
                var abierto by remember(c.id) { mutableStateOf(false) }
                Text(c.texto, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    maxLines = if (abierto) Int.MAX_VALUE else 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().clickable { abierto = !abierto }.animateContentSize())
                if (!abierto && c.texto.lines().size > 2) {
                    Text("Ver texto completo", style = MaterialTheme.typography.labelSmall, color = cs.primary,
                        modifier = Modifier.clickable { abierto = true }.padding(top = 2.dp))
                }
                c.detalle?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** "2026-11-22T19:01:10-03:00" → "22 nov · 19:01" (o "Hoy · 19:01"). */
private fun fechaCorta(iso: String): String = runCatching {
    val f = java.time.OffsetDateTime.parse(iso).atZoneSameInstant(java.time.ZoneId.systemDefault())
    val hoy = java.time.LocalDate.now()
    val dia = when (f.toLocalDate()) {
        hoy -> "Hoy"
        hoy.minusDays(1) -> "Ayer"
        else -> f.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", esCL))
    }
    "$dia · " + f.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
}.getOrDefault(iso.take(16).replace('T', ' '))
