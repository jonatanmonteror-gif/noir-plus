package com.noirplus.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.noirplus.tv.data.DeviceGate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Cuenta del proveedor enviada desde el panel de la web: se enseña servidor y usuario y se activa solo si se confirma.
 * Al activarla se comprueba con el proveedor; si falla, se dice por qué y se puede reintentar.
 */
@Composable
fun OfferDialog(offer: DeviceGate.Offer) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val fr = remember { FocusRequester() }
    val host = remember(offer) { runCatching { android.net.Uri.parse(offer.server).host }.getOrNull() ?: offer.server }

    fun activate() {
        if (busy) return
        busy = true; error = null
        scope.launch {
            val err = connectAccount("", "xtream", offer.server, offer.user, offer.pass, "")
            busy = false
            if (err == null) {
                DeviceGate.answerOffer(offer, true)
                nav.reset(Screen.Main)
            } else error = err
        }
    }

    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 460.dp).padding(20.dp).clip(RoundedCornerShape(18.dp)).background(Col.Surface2).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Cuenta nueva para este aparato", color = Col.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("Se ha asignado una cuenta a este aparato desde el panel de Noir+. ¿Quieres activarla?",
                    color = Col.Sub, fontSize = 14.sp, lineHeight = 20.sp)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.06f)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (DeviceGate.admin.value) Text("Servidor: $host", color = Col.Text, fontSize = 14.sp)
                    Text("Usuario: ${offer.user}", color = Col.Text, fontSize = 14.sp)
                }
                if (Repo_hasAccount()) Text("Sustituirá a la cuenta que tienes ahora en este aparato.", color = Col.Sub, fontSize = 13.sp)
                error?.let { Text(it, color = Col.Error, fontSize = 13.sp, textAlign = TextAlign.Start) }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OfferButton(if (busy) "Activando…" else if (error != null) "Reintentar" else "Activar", true, Modifier.weight(1f), fr) { activate() }
                    OfferButton("Ahora no", false, Modifier.weight(1f)) { if (!busy) scope.launch { DeviceGate.answerOffer(offer, false) } }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(150); runCatching { fr.requestFocus() } }
}

private fun Repo_hasAccount(): Boolean = com.noirplus.tv.data.Repo.prefs.hasAccount()

@Composable
private fun OfferButton(text: String, primary: Boolean, modifier: Modifier, fr: FocusRequester? = null, onClick: () -> Unit) {
    Focusable(modifier, shape = RoundedCornerShape(50), focusScale = 1.04f, focusRequester = fr, onClick = onClick) { focused ->
        Text(
            text,
            Modifier.fillMaxWidth().background(if (focused || primary) Color.White else Color.White.copy(alpha = 0.14f)).padding(vertical = 12.dp),
            color = if (focused || primary) Color.Black else Col.Text,
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, textAlign = TextAlign.Center,
        )
    }
}

/** Mensaje enviado desde el panel de Noir+: se enseña una vez y «Entendido» lo marca como leído. */
@Composable
fun PanelMessageDialog(msg: DeviceGate.Msg) {
    val fr = remember { FocusRequester() }
    Dialog(onDismissRequest = { DeviceGate.ackMessage(msg) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 480.dp).padding(20.dp).clip(RoundedCornerShape(18.dp)).background(Col.Surface2).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("Mensaje de Noir+", color = Col.Sub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(msg.text, color = Col.Text, fontSize = 18.sp, lineHeight = 25.sp)
                OfferButton("Entendido", true, Modifier.fillMaxWidth(), fr) { DeviceGate.ackMessage(msg) }
            }
        }
    }
    LaunchedEffect(Unit) { delay(150); runCatching { fr.requestFocus() } }
}
