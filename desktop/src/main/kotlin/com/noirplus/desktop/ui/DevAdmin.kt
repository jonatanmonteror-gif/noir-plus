package com.noirplus.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.desktop.data.DeviceGate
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
    LaunchedEffect(Unit) {
        while (true) {
            val l = DeviceGate.devices()
            if (l != null) { list = l; error = false } else error = true
            delay(30_000)
        }
    }
    Text("Quién usa Noir+ y desde dónde (ubicación aproximada).", color = Col.Sub, fontSize = 12.sp)
    when {
        list == null && error -> Text("No se pudo cargar la lista de aparatos.", color = Col.Sub, fontSize = 13.sp)
        list == null -> Text("Cargando aparatos…", color = Col.Sub, fontSize = 13.sp)
    }
    list?.forEach { d ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Col.Surface2).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${d.name} · ${KINDS[d.kind] ?: d.kind}" + if (d.me) "  (este)" else "", color = Col.Text, fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(d.place.ifBlank { d.ip }, d.isp + if (d.hosting) " ⚠️ centro de datos" else "").filter { it.isNotBlank() }.joinToString(" · "),
                    color = Col.Sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("IP ${d.ip} · Lista: ${d.user.ifBlank { "—" }} · v${d.ver} · primera vez ${fmt(d.first)} · última ${fmt(d.seen)}",
                    color = Col.Sub, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val (label, col) = when (d.status) {
                "allowed" -> (if (d.admin) "🛠 Desarrollador" else "Permitido") to Color(0xFF4CC38A)
                "blocked" -> "Bloqueado" to Color(0xFFEF6B5B)
                else -> "Pide permiso" to Color(0xFFE0A43A)
            }
            Text(label, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 10.dp).clip(RoundedCornerShape(50)).background(col).padding(horizontal = 9.dp, vertical = 4.dp))
            if (!d.me) {
                if (d.status != "allowed") NButton("Permitir", primary = true) { scope.launch { DeviceGate.devices(d.id to "allowed")?.let { list = it } } }
                if (d.status != "blocked") { Spacer(Modifier.width(6.dp)); NButton("Bloquear") { scope.launch { DeviceGate.devices(d.id to "blocked")?.let { list = it } } } }
            }
        }
    }
}
