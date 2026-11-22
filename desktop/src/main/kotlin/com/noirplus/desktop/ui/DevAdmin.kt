package com.noirplus.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Computer
import androidx.compose.foundation.clickable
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
    Text("Quién usa Noir+ y desde dónde. La ubicación es aproximada (sale de la conexión a internet).", color = Col.Sub, fontSize = 12.sp)
    when {
        list == null && error -> Text("No se pudo cargar la lista de aparatos.", color = Col.Sub, fontSize = 13.sp)
        list == null -> Text("Cargando aparatos…", color = Col.Sub, fontSize = 13.sp)
    }
    val all = list ?: return
    val groups = listOf(
        "Piden permiso" to all.filter { it.status == "pending" },
        "Con permiso" to all.filter { it.status == "allowed" },
        "Bloqueados" to all.filter { it.status == "blocked" },
    ).filter { it.second.isNotEmpty() }
    groups.forEach { (title, items) ->
        Text("$title · ${items.size}", color = Col.Sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
        items.forEach { d -> DeviceRow(d) { to -> scope.launch { DeviceGate.devices(d.id to to)?.let { list = it } } } }
    }
}

@Composable
private fun DeviceRow(d: DeviceGate.Dev, onSet: (String) -> Unit) {
    val icon = when (d.kind) {
        "tv" -> androidx.compose.material.icons.Icons.Filled.Tv
        "movil" -> androidx.compose.material.icons.Icons.Filled.Smartphone
        else -> androidx.compose.material.icons.Icons.Filled.Computer
    }
    val (label, col) = when {
        d.status == "pending" -> "Pide permiso" to Color(0xFFE0A43A)
        d.status == "blocked" -> "Bloqueado" to Color(0xFFEF6B5B)
        d.admin -> "Desarrollador" to Color(0xFF8AB4F8)
        else -> "Con permiso" to Color(0xFF4CC38A)
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Col.Surface2)
            .then(if (d.status == "pending") Modifier.border(1.dp, col.copy(alpha = 0.6f), RoundedCornerShape(14.dp)) else Modifier)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(col.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            androidx.compose.material3.Icon(icon, null, tint = col, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.name, color = Col.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                Text("  ${KINDS[d.kind] ?: d.kind}", color = Col.Sub, fontSize = 13.sp)
                if (d.me) Text("ESTE", color = Col.Text, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
                    modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.12f))
                        .padding(horizontal = 5.dp, vertical = 2.dp))
            }
            Text(listOf(d.place.ifBlank { "Ubicación desconocida" }, d.isp).filter { it.isNotBlank() }.joinToString("  ·  ") +
                if (d.hosting) "  ·  ⚠ centro de datos" else "",
                color = if (d.hosting) Color(0xFFE0A43A) else Col.Text.copy(alpha = 0.75f), fontSize = 12.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            Text("Lista ${d.user.ifBlank { "—" }}  ·  v${d.ver}  ·  última vez ${fmt(d.seen)}  ·  IP ${d.ip}", color = Col.Sub, fontSize = 11.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            // Estado: punto de color y texto, discreto
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(col))
            Text(label, color = col, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, end = 12.dp))
            if (!d.me) {
                if (d.status != "allowed") SmallBtn("Permitir", Color.White, Color.Black) { onSet("allowed") }
                if (d.status != "blocked") { Spacer(Modifier.width(6.dp)); SmallBtn("Bloquear", Color.Transparent, Color(0xFFEF6B5B), outline = true) { onSet("blocked") } }
            }
        }
    }
}

@Composable
private fun SmallBtn(text: String, bg: Color, fg: Color, outline: Boolean = false, onClick: () -> Unit) {
    Text(text, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg)
            .then(if (outline) Modifier.border(1.dp, fg.copy(alpha = 0.6f), RoundedCornerShape(50)) else Modifier)
            .clickable(onClick = onClick).pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 14.dp, vertical = 7.dp))
}
