package com.noirplus.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.tv.data.DeviceGate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val KINDS = mapOf("tv" to "Tele", "movil" to "Móvil", "windows" to "Windows")
private fun fmt(t: Long) = if (t <= 0) "—" else SimpleDateFormat("d MMM, HH:mm", Locale("es", "ES")).format(Date(t))

/** Ajustes → Desarrollador: quién usa Noir+, desde dónde, y permitir o bloquear. */
@Composable
fun DevicesAdmin() {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<DeviceGate.Dev>?>(null) }
    var error by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<DeviceGate.Dev?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            val l = DeviceGate.devices()
            if (l != null) { list = l; error = false } else error = true
            delay(30_000)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            list == null && error -> Text("No se pudo cargar la lista de aparatos.", color = Col.Sub, fontSize = 13.sp)
            list == null -> Text("Cargando aparatos…", color = Col.Sub, fontSize = 13.sp)
        }
        list?.forEach { d ->
            Focusable(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), focusScale = 1.01f, key = "dev-${d.id}",
                onClick = { if (!d.me) open = d }) { focused ->
                Row(Modifier.fillMaxWidth().background(if (focused) Color.White else Col.Surface).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${d.name} · ${KINDS[d.kind] ?: d.kind}" + if (d.me) "  (este)" else "", color = if (focused) Color.Black else Col.Text,
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(d.place.ifBlank { d.ip }, d.isp + if (d.hosting) " ⚠️ centro de datos" else "").filter { it.isNotBlank() }.joinToString(" · "),
                            color = if (focused) Color.Black.copy(alpha = 0.65f) else Col.Sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Lista: ${d.user.ifBlank { "—" }} · v${d.ver} · última vez ${fmt(d.seen)}", color = if (focused) Color.Black.copy(alpha = 0.55f) else Col.Sub,
                            fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val (label, col) = when (d.status) {
                        "allowed" -> (if (d.admin) "🛠 Desarrollador" else "Permitido") to Color(0xFF4CC38A)
                        "blocked" -> "Bloqueado" to Color(0xFFEF6B5B)
                        else -> "Pide permiso" to Color(0xFFE0A43A)
                    }
                    Text(label, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 10.dp).clip(RoundedCornerShape(50)).background(col).padding(horizontal = 9.dp, vertical = 4.dp))
                }
            }
        }
    }
    open?.let { d ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { open = null }) {
            Column(Modifier.width(420.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF1C1C1F)).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${d.name} · ${KINDS[d.kind] ?: d.kind}", color = Col.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("Ubicación aproximada: ${d.place.ifBlank { "desconocida" }}\nInternet: ${d.isp.ifBlank { "—" }}${if (d.hosting) " (centro de datos, no una casa)" else ""}\n" +
                    "IP: ${d.ip}\nLista: ${d.user.ifBlank { "—" }} · Versión ${d.ver}\nPrimera vez: ${fmt(d.first)} · Última: ${fmt(d.seen)}",
                    color = Col.Sub, fontSize = 13.sp, lineHeight = 19.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (d.status != "allowed") DialogButton("Permitir", primary = true, modifier = Modifier.weight(1f)) {
                        scope.launch { DeviceGate.devices(d.id to "allowed")?.let { list = it }; open = null }
                    }
                    if (d.status != "blocked") DialogButton("Bloquear", modifier = Modifier.weight(1f)) {
                        scope.launch { DeviceGate.devices(d.id to "blocked")?.let { list = it }; open = null }
                    }
                    DialogButton("Cerrar", modifier = Modifier.weight(1f)) { open = null }
                }
            }
        }
    }
}

/** Aviso en Inicio cuando alguien espera tu permiso (solo en aparatos de desarrollador). */
@Composable
fun DevPendingNotice() {
    val n = DeviceGate.pending.value
    if (!DeviceGate.admin.value || n <= 0) return
    var shown by remember(n) { mutableStateOf(true) }
    LaunchedEffect(n) { delay(9000); shown = false }
    if (!shown) return
    Box(Modifier.fillMaxWidth().padding(top = 70.dp), contentAlignment = Alignment.TopCenter) {
        Text(if (n == 1) "🛠 Un aparato pide permiso · Ajustes → Desarrollador" else "🛠 $n aparatos piden permiso · Ajustes → Desarrollador",
            color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFE0A43A)).padding(horizontal = 16.dp, vertical = 8.dp))
    }
}
