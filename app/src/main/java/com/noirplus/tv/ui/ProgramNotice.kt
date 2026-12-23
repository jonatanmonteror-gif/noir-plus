package com.noirplus.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.tv.data.PlayRequest
import com.noirplus.tv.data.ProgramReminders
import com.noirplus.tv.data.Repo
import kotlinx.coroutines.delay

/**
 * Aviso de un programa de la guía. Fuera del reproductor lleva botones; viendo algo es solo un cartel
 * de unos segundos (no quita el mando al vídeo) y los botones salen al volver.
 */
@Composable
fun ProgramNotice(inPlayer: Boolean) {
    val nav = LocalNav.current
    var due by remember { mutableStateOf<ProgramReminders.Reminder?>(null) }
    var flashed by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            due = runCatching { ProgramReminders.due() }.getOrNull()
            delay(15_000)
        }
    }
    val r = due ?: return
    if (inPlayer) {
        if (flashed == r.id) return
        LaunchedEffect(r.id) { delay(9000); flashed = r.id }
    }
    val fr = remember { FocusRequester() }
    if (!inPlayer) LaunchedEffect(r.id) { delay(200); runCatching { fr.requestFocus() } }
    fun close() { ProgramReminders.remove(r); due = null }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 420.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xF20C0C0E))
                .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(16.dp)).padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Text(if (System.currentTimeMillis() >= r.start) "Ya ha empezado" else "Empieza ahora", color = Col.Sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(r.title, color = Col.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(r.channel.name, color = Col.Sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!inPlayer) Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("Ver", primary = true, key = "prog-see", focusRequester = fr) {
                    close()
                    Repo.source?.let { src ->
                        nav.push(Screen.Player(PlayRequest(url = src.streamUrl(r.channel), title = r.channel.name, key = r.channel.key,
                            image = r.channel.image, isLive = true, channels = listOf(r.channel), channelNumbers = listOf(r.number))))
                    }
                }
                ActionButton("Cerrar", key = "prog-close") { close() }
            }
        }
    }
}
