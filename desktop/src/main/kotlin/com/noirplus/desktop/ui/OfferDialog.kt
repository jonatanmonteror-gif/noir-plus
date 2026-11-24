package com.noirplus.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.desktop.data.DeviceGate
import com.noirplus.desktop.data.Repo
import com.noirplus.desktop.data.Store
import com.noirplus.desktop.data.xtreamLoginAuto
import kotlinx.coroutines.launch

/** Cuenta del proveedor enviada desde el panel de la web: se enseña y se activa solo si se confirma. */
@Composable
fun OfferDialog(offer: DeviceGate.Offer) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val host = remember(offer) { runCatching { java.net.URI(offer.server).host }.getOrNull() ?: offer.server }
    val hadAccount = remember { Store.hasAccount }

    fun activate() {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                val ok = xtreamLoginAuto(offer.server, offer.user.trim(), offer.pass.trim())
                Store.saveXtream(ok, offer.user.trim(), offer.pass.trim())
                Repo.rebuild()
                DeviceGate.answerOffer(offer, true)
            } catch (t: Throwable) {
                error = t.message ?: "No se ha podido conectar con el proveedor"
            } finally { busy = false }
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f))
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 480.dp).clip(RoundedCornerShape(18.dp)).background(Col.Surface).padding(26.dp),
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
            if (hadAccount) Text("Sustituirá a la cuenta que tienes ahora en este aparato.", color = Col.Sub, fontSize = 13.sp)
            error?.let { Text(it, color = Color(0xFFE57373), fontSize = 13.sp) }
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NButton(if (busy) "Activando…" else if (error != null) "Reintentar" else "Activar", primary = true) { activate() }
                NButton("Ahora no") { if (!busy) scope.launch { DeviceGate.answerOffer(offer, false) } }
            }
        }
    }
}

/** Mensaje enviado desde el panel de Noir+: se enseña una vez y «Entendido» lo marca como leído. */
@Composable
fun PanelMessageDialog(msg: DeviceGate.Msg) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f))
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 500.dp).clip(RoundedCornerShape(18.dp)).background(Col.Surface).padding(26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Mensaje de Noir+", color = Col.Sub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(msg.text, color = Col.Text, fontSize = 18.sp, lineHeight = 25.sp)
            NButton("Entendido", primary = true) { DeviceGate.ackMessage(msg) }
        }
    }
}
