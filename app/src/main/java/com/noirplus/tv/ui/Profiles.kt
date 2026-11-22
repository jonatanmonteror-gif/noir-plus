package com.noirplus.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.tv.data.Prefs
import com.noirplus.tv.data.Repo
import kotlinx.coroutines.delay

/** Se pregunta «¿Quién está viendo?» una vez por cada vez que se abre la app (si hay más de un perfil). */
object ProfileGate {
    var asked = false
}

/** Colores de los avatares (por número de perfil). */
private val AVATAR = listOf(
    Color(0xFF3A6EA5), Color(0xFFB5523B), Color(0xFF5E8C4A), Color(0xFF8A5BA8), Color(0xFFC08A2E), Color(0xFF3F8F8A),
)

fun avatarColor(id: Int): Color = AVATAR[id.mod(AVATAR.size)]

/**
 * Cambia de perfil. Para salir de un perfil infantil a otro de adultos hace falta el PIN (si hay PIN).
 * Devuelve false si hace falta pedir el PIN antes.
 */
fun needsPinToSwitch(target: Prefs.Profile): Boolean {
    val p = Repo.prefs
    return p.isKids && !target.kids && p.pin.isNotEmpty()
}

fun switchProfile(id: Int) {
    val p = Repo.prefs
    if (p.profileId == id) return
    p.profileId = id
    Memo.clear()
}

@Composable
fun ProfileAvatar(p: Prefs.Profile, size: Int, focused: Boolean = false) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(avatarColor(p.id))
            .then(if (focused) Modifier.border(3.dp, Color.White, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(p.name.trim().take(1).uppercase().ifEmpty { "?" }, color = Color.White, fontSize = (size * 0.42f).sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Pantalla «¿Quién está viendo?». */
@Composable
fun WhoIsWatching(onDone: () -> Unit) {
    val prefs = Repo.prefs
    val d = LocalDims.current
    val list = remember(prefs.changes.intValue) { prefs.profiles() }
    var pinFor by remember { mutableStateOf<Prefs.Profile?>(null) }
    val firstFr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(120); runCatching { firstFr.requestFocus() } }
    androidx.activity.compose.BackHandler { onDone() }
    fun pick(p: Prefs.Profile) {
        if (needsPinToSwitch(p)) pinFor = p else { switchProfile(p.id); onDone() }
    }
    Box(Modifier.fillMaxSize().background(Col.Bg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("¿Quién está viendo?", color = Col.Text, fontFamily = InterDisplay, fontSize = if (d.compact) 24.sp else 30.sp,
                fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(if (d.compact) 28.dp else 40.dp))
            val size = if (d.compact) 76 else 104
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(if (d.compact) 18.dp else 30.dp),
            ) {
                list.forEachIndexed { i, p ->
                    Focusable(
                        Modifier.width((size + 24).dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), focusScale = 1f,
                        focusRequester = if (p.id == prefs.profileId || (i == 0 && list.none { it.id == prefs.profileId })) firstFr else null,
                        onClick = { pick(p) },
                    ) { focused ->
                        Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            ProfileAvatar(p, size, focused)
                            Spacer(Modifier.height(10.dp))
                            Text(p.name, color = if (focused) Color.White else Col.Text.copy(alpha = 0.85f), fontSize = 14.sp,
                                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            if (p.kids) Text("Infantil", color = Col.Sub, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
    pinFor?.let { target ->
        PinDialog("PIN para salir del perfil infantil", onCancel = { pinFor = null }) { pin ->
            if (pin == prefs.pin) { pinFor = null; switchProfile(target.id); onDone(); null } else "PIN incorrecto"
        }
    }
}
