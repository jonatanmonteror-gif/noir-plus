package com.noirplus.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.desktop.data.DeviceGate
import com.noirplus.desktop.data.Sync
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Pantalla mientras este ordenador no tiene permiso para usar Noir+. */
@Composable
fun GateScreen(state: DeviceGate.State) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(state) {
        if (state == DeviceGate.State.PENDING || state == DeviceGate.State.OFFLINE) {
            while (true) { delay(20_000); DeviceGate.check() }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 520.dp).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Logo(40)
            Spacer(Modifier.height(18.dp))
            val (title, text) = when (state) {
                DeviceGate.State.CHECKING -> "Comprobando…" to "Un momento."
                DeviceGate.State.PENDING -> "Esperando permiso" to
                    "Este ordenador («${Sync.deviceName}») todavía no tiene permiso para usar Noir+. Ya se ha avisado al administrador; en cuanto lo apruebe, entrarás solo."
                DeviceGate.State.BLOCKED -> "Sin permiso" to "Este ordenador no tiene permiso para usar Noir+."
                DeviceGate.State.OFFLINE -> "Sin conexión" to "No se ha podido comprobar el permiso de este ordenador. Revisa internet."
                DeviceGate.State.ALLOWED -> "" to ""
            }
            Text(title, color = Col.Text, fontFamily = InterDisplay, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text(text, color = Col.Sub, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
            if (state != DeviceGate.State.CHECKING) {
                Spacer(Modifier.height(10.dp))
                NButton("Comprobar de nuevo", primary = true) { scope.launch { DeviceGate.check() } }
            }
        }
    }
}
