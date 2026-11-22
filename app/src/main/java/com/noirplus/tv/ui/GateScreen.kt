package com.noirplus.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.tv.data.DeviceGate
import com.noirplus.tv.data.Sync
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Pantalla mientras este aparato no tiene permiso para usar Noir+. */
@Composable
fun GateScreen(state: DeviceGate.State) {
    val scope = rememberCoroutineScope()
    // Esperando permiso: se vuelve a preguntar sola cada 20 segundos
    LaunchedEffect(state) {
        if (state == DeviceGate.State.PENDING || state == DeviceGate.State.OFFLINE) {
            while (true) { delay(20_000); DeviceGate.check() }
        }
    }
    Box(Modifier.fillMaxSize().background(Col.Bg), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 520.dp).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Logo(40)
            Spacer(Modifier.height(18.dp))
            val (title, text) = when (state) {
                DeviceGate.State.CHECKING -> "Comprobando…" to "Un momento."
                DeviceGate.State.PENDING -> "Esperando permiso" to
                    "Este aparato («${Sync.deviceName}») todavía no tiene permiso para usar Noir+. Ya se ha avisado al administrador; en cuanto lo apruebe, entrarás solo."
                DeviceGate.State.BLOCKED -> "Sin permiso" to "Este aparato no tiene permiso para usar Noir+."
                DeviceGate.State.OFFLINE -> "Sin conexión" to "No se ha podido comprobar el permiso de este aparato. Revisa internet."
                DeviceGate.State.ALLOWED -> "" to ""
            }
            Text(title, color = Col.Text, fontFamily = InterDisplay, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text(text, color = Col.Sub, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
            if (state != DeviceGate.State.CHECKING) {
                Spacer(Modifier.height(10.dp))
                ActionButton("Comprobar de nuevo", primary = true, key = "gate-retry") { scope.launch { DeviceGate.check() } }
            }
        }
    }
}
