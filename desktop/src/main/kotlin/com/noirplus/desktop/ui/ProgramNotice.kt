package com.noirplus.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import com.noirplus.desktop.data.*
import kotlinx.coroutines.delay

/** «Empieza ahora»: salta cuando toca un programa con aviso, estés donde estés. Viendo algo se quita solo a los 20 s. */
@Composable
fun ProgramNotice(modifier: Modifier) {
    val nav = LocalNav.current
    var due by remember { mutableStateOf<ProgramReminders.Reminder?>(null) }
    val changes = Store.changes.intValue
    LaunchedEffect(changes) { while (true) { due = ProgramReminders.due(); delay(10_000) } }
    val r = due ?: return
    val watching = PlayerHost.req != null && !PlayerHost.mini
    if (watching && PlayerHost.req?.key == r.channel.key) { LaunchedEffect(r.id) { ProgramReminders.remove(r); due = null }; return }
    LaunchedEffect(r.id, watching) { if (watching) { delay(20_000); ProgramReminders.remove(r); due = null } }
    fun close() { ProgramReminders.remove(r); due = null }
    Row(
        modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xF20C0C0E))
            .border(1.dp, Color.White.copy(alpha = 0.32f), RoundedCornerShape(18.dp)).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.widthIn(max = 380.dp).padding(end = 18.dp)) {
            val left = r.start - System.currentTimeMillis()
            Text((if (left > 0) "Empieza ahora mismo" else "Ha empezado a las ${hhmm(r.start)}") + " · ${r.channel.name}", color = Col.Sub, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(r.title, color = Col.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp))
        }
        NButton("Ver", primary = true) {
            close()
            // Si estabas viendo otra cosa, se guarda por dónde ibas
            runCatching { PlayerHost.beforeExit?.invoke() }
            val list = LiveIndex.current?.let { i -> i.channelOf(r.channel.key)?.let { c -> i.byTheme(c.theme).map { it.item } } }
                ?.takeIf { l -> l.any { it.key == r.channel.key } } ?: listOf(r.channel)
            nav.push(Screen.Player(liveRequest(r.channel, list)))
        }
        Spacer(Modifier.width(8.dp))
        NButton("Cerrar") { close() }
    }
}
