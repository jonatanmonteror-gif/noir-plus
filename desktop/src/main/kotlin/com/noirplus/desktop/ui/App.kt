package com.noirplus.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.desktop.BuildInfo
import com.noirplus.desktop.data.Repo
import com.noirplus.desktop.data.Store
import com.noirplus.desktop.data.Updater
import kotlinx.coroutines.launch

/** Teclado global: el último manejador registrado (p. ej. el reproductor) recibe las teclas primero. */
object KeyBus {
    private val handlers = mutableListOf<(KeyEvent) -> Boolean>()
    fun dispatch(e: KeyEvent): Boolean {
        for (h in handlers.reversed()) if (h(e)) return true
        return false
    }
    fun add(h: (KeyEvent) -> Boolean) { handlers.add(h) }
    fun remove(h: (KeyEvent) -> Boolean) { handlers.remove(h) }
}

@Composable
fun KeyHandler(handler: (KeyEvent) -> Boolean) {
    val h by rememberUpdatedState(handler)
    DisposableEffect(Unit) {
        val f: (KeyEvent) -> Boolean = { h(it) }
        KeyBus.add(f)
        onDispose { KeyBus.remove(f) }
    }
}

@Composable
fun App() {
    val changes = Store.changes.intValue
    val hasAccount = remember(changes) { Store.hasAccount }
    // Permiso por aparato: se comprueba al abrir y cada 10 minutos
    LaunchedEffect(Unit) {
        com.noirplus.desktop.data.DeviceGate.init()
        // Cada 4 minutos: permiso al día y, para el panel, que sigue en uso y si está reproduciendo
        while (true) {
            com.noirplus.desktop.data.DeviceGate.check(); kotlinx.coroutines.delay(4 * 60_000L)
        }
    }
    val gate = com.noirplus.desktop.data.DeviceGate.state.value
    if (gate != com.noirplus.desktop.data.DeviceGate.State.ALLOWED) { Box(Modifier.fillMaxSize().background(Col.Bg)) { GateScreen(gate) }; return }
    Box(Modifier.fillMaxSize().background(Col.Bg)) {
        if (!hasAccount) SetupScreen() else Shell()
        // Sin cuenta todavía: se pregunta al panel cada 15 s por si le asignas una
        LaunchedEffect(hasAccount) {
            while (!Store.hasAccount) { kotlinx.coroutines.delay(15_000); com.noirplus.desktop.data.DeviceGate.check() }
        }
        CrashNotice()
        WhatsNewAfterUpdate()
        NotesHost.Render()
        // Desarrollador: aviso cuando alguien espera tu permiso
        val pend = com.noirplus.desktop.data.DeviceGate.pending.value
        if (com.noirplus.desktop.data.DeviceGate.admin.value && pend > 0) Text(
            if (pend == 1) "🛠 Un aparato pide permiso · Ajustes → Desarrollador" else "🛠 $pend aparatos piden permiso · Ajustes → Desarrollador",
            color = Color.Black, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                .background(Color(0xFFE0A43A)).padding(horizontal = 16.dp, vertical = 8.dp))
        // Al abrir: si el servidor no responde, se prueba solo con los otros del proveedor
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(3000); runCatching { Repo.checkServer() } }
        Repo.serverNotice.value?.let { msg ->
            LaunchedEffect(msg) { kotlinx.coroutines.delay(7000); Repo.serverNotice.value = null }
            Box(Modifier.fillMaxSize().padding(bottom = 40.dp), contentAlignment = Alignment.BottomCenter) {
                Text(msg, color = Color.White, fontSize = 15.sp,
                    modifier = Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xE61E1E22)).padding(horizontal = 20.dp, vertical = 12.dp))
            }
        }
        // Cuenta enviada desde el panel de la web: se pide confirmación antes de activarla
        // Mensaje enviado desde el panel
        com.noirplus.desktop.data.DeviceGate.message.value?.let { PanelMessageDialog(it) }
        // Varios perfiles: al abrir se elige quién está viendo (y desde Ajustes, cuando quieras)
        var gate by remember { mutableStateOf(!ProfileGate.asked && Store.hasAccount && Store.profiles().size > 1) }
        if (hasAccount && (gate || ProfileGate.open.value)) WhoIsWatching { ProfileGate.asked = true; gate = false; ProfileGate.open.value = false }
    }
}

@Composable
private fun Shell() {
    val nav = remember { Nav(Screen.Home) }
    var update by remember { mutableStateOf<Updater.Release?>(null) }
    LaunchedEffect(Unit) { update = runCatching { Updater.check() }.getOrNull() }
    // Sincronización: al abrir y cada 3 minutos mientras Noir+ está abierto
    LaunchedEffect(Unit) {
        while (true) {
            com.noirplus.desktop.data.Sync.request(0)
            kotlinx.coroutines.delay(180_000)
        }
    }
    // Listas: se actualizan siempre al abrir, y luego cada 30 minutos (se mira cada 5 min)
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(8_000)
        while (true) {
            runCatching { Repo.autoRefreshIfDue() }
            kotlinx.coroutines.delay(5 * 60_000L)
        }
    }

    // F11 = pasar de pantalla completa a ventana y al revés (en el reproductor, F11 hace su propia pantalla completa)
    KeyHandler { e ->
        if (e.type == KeyEventType.KeyDown && e.key == Key.F11 && (PlayerHost.req == null || PlayerHost.mini)) { toggleWindowMode(); true } else false
    }

    // Esc / Retroceso = volver atrás
    KeyHandler { e ->
        if (e.type == KeyEventType.KeyDown && (e.key == Key.Escape || e.key == Key.Backspace) && (PlayerHost.req == null || PlayerHost.mini)) {
            if (nav.stack.size > 1) { nav.pop(); true } else false
        } else false
    }

    CompositionLocalProvider(LocalNav provides nav) {
        val cur = nav.current
        // El reproductor vive fuera de la navegación: así se puede minimizar y seguir navegando
        LaunchedEffect(cur) {
            if (cur is Screen.Player) { PlayerHost.open(cur.req); nav.pop() }
        }
        Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = cur,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                    label = "screen",
                ) { s ->
                    // El hueco del menú va dentro: así la imagen de la portada llega hasta el borde
                    Box(Modifier.fillMaxSize().padding(start = SIDE)) {
                    when (s) {
                        Screen.Home -> HomeScreen()
                        Screen.Live -> LiveScreen()
                        Screen.Guide -> GuideScreen()
                        Screen.Movies -> BrowseScreen(com.noirplus.desktop.data.Kind.MOVIE)
                        Screen.Series -> BrowseScreen(com.noirplus.desktop.data.Kind.SERIES)
                        Screen.Upcoming -> UpcomingScreen()
                        Screen.MyList -> MyListScreen()
                        Screen.MyContent -> MyContentScreen()
                        Screen.Search -> SearchScreen()
                        Screen.Settings -> SettingsScreen()
                        is Screen.Detail -> DetailScreen(s.item)
                        is Screen.Category -> CategoryScreen(s.kind, s.cat)
                        is Screen.Player -> {}
                        is Screen.Person -> PersonScreen(s.id, s.name)
                        is Screen.UpInfo -> UpcomingInfoScreen(s.up)
                    }
                    }
                }
                update?.let { r ->
                    UpdateBanner(r, Modifier.align(Alignment.BottomEnd).padding(24.dp)) { update = null }
                }
                NewEpisodeBanner(Modifier.align(Alignment.TopEnd).padding(24.dp))
            }
            Sidebar(nav, over = cur == Screen.Home || cur is Screen.Detail)
        }
        PlayerHost.req?.let { r ->
            key(PlayerHost.session) {
                val mini = PlayerHost.mini
                Box(
                    if (mini) Modifier.align(Alignment.BottomEnd).padding(24.dp).size(440.dp, 248.dp)
                        .shadow(24.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(14.dp))
                    else Modifier.fillMaxSize()
                ) { PlayerScreen(r, mini) }
            }
        }
        ProgramNotice(Modifier.align(Alignment.TopCenter).padding(top = 28.dp))
        }
    }
}

@Composable
private fun Sidebar(nav: Nav, over: Boolean) {
    val changes = Store.changes.intValue
    val root = nav.stack.first()
    fun go(s: Screen) { ScreenMemo.clear(); nav.tab(s) }
    val myContentOn = remember(changes) { Store.myContentOn && Store.myContentUrl.isNotBlank() && Store.profile.myContent }
    Column(
        Modifier.width(SIDE).fillMaxHeight()
            // Encima de una portada o una ficha, el menú deja ver la imagen
            .background(if (over) androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color(0xB3050506), Color.Transparent))
                else androidx.compose.ui.graphics.SolidColor(Color(0xFF070708))).padding(horizontal = 16.dp, vertical = 26.dp),
    ) {
        Box(Modifier.padding(start = 10.dp, bottom = 22.dp)) { Logo(30) }
        // Cambio rápido de perfil: avatar + nombre del perfil en uso; al pulsar, "¿Quién está viendo?"
        if (remember(changes) { Store.profiles().size > 1 }) {
            val cur = remember(changes) { Store.profile }
            val src = remember { MutableInteractionSource() }
            val hovered by src.collectIsHoveredAsState()
            Row(
                Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (hovered) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.04f))
                    .hoverable(src).clickable(interactionSource = src, indication = null) { ProfileGate.open.value = true }
                    .pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AvatarTile(cur.avatar, cur.name, cur.id, 30)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(cur.name, color = Col.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text("Cambiar de perfil", color = Col.Sub, fontSize = 11.sp)
                }
                Icon(Icons.Outlined.ExpandMore, null, tint = Col.Sub, modifier = Modifier.size(18.dp))
            }
        }
        NavItem(Icons.Outlined.Home, Icons.Filled.Home, "Inicio", root == Screen.Home) { go(Screen.Home) }
        NavItem(Icons.Outlined.LiveTv, Icons.Filled.LiveTv, "Directo", root == Screen.Live) { go(Screen.Live) }
        NavItem(Icons.Outlined.Schedule, Icons.Filled.Schedule, "Programación", root == Screen.Guide) { go(Screen.Guide) }
        NavItem(Icons.Outlined.Movie, Icons.Filled.Movie, "Películas", root == Screen.Movies) { go(Screen.Movies) }
        NavItem(Icons.Outlined.Tv, Icons.Filled.Tv, "Series", root == Screen.Series) { go(Screen.Series) }
        if (myContentOn) NavItem(Icons.Outlined.VideoLibrary, Icons.Filled.VideoLibrary, "Mi contenido", root == Screen.MyContent) { go(Screen.MyContent) }
        NavItem(Icons.Outlined.Event, Icons.Filled.Event, "Próximos", root == Screen.Upcoming) { go(Screen.Upcoming) }
        NavItem(Icons.Outlined.BookmarkBorder, Icons.Filled.Bookmark, "Mi Noir+", root == Screen.MyList) { go(Screen.MyList) }
        NavItem(Icons.Outlined.Search, Icons.Filled.Search, "Buscar", root == Screen.Search) { go(Screen.Search) }
        Spacer(Modifier.weight(1f))
        NavItem(Icons.Outlined.Settings, Icons.Filled.Settings, "Ajustes", root == Screen.Settings) { go(Screen.Settings) }
        // Abajo: pasar a ventana o a pantalla completa (también con F11) y, sin barra de título, minimizar y salir
        val isFull = com.noirplus.desktop.LocalWindowMode.current != "window"
        val ws = com.noirplus.desktop.LocalWindowState.current
        Row(Modifier.padding(start = 4.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NavMini(if (isFull) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, if (isFull) "En ventana (F11)" else "Pantalla completa (F11)") { toggleWindowMode() }
            if (isFull) {
                NavMini(Icons.Filled.Minimize, "Minimizar") { ws.isMinimized = true }
                NavMini(Icons.Filled.Close, "Salir") { quitApp() }
            }
        }
        Text("v${BuildInfo.DISPLAY}", color = Col.Sub.copy(alpha = 0.5f), fontSize = 11.sp, modifier = Modifier.padding(start = 12.dp, top = 10.dp))
    }
}

@Composable
private fun NavItem(icon: ImageVector, iconSel: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(10.dp))
            .background(when { selected -> Color.White; hovered -> Color.White.copy(alpha = 0.08f); else -> Color.Transparent })
            .hoverable(src).clickable(interactionSource = src, indication = null) { onClick() }
            .pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (selected) iconSel else icon, null, tint = if (selected) Color.Black else Col.Text, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, color = if (selected) Color.Black else Col.Text, fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
    }
}

@Composable
private fun UpdateBanner(r: Updater.Release, modifier: Modifier, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(
        modifier.width(340.dp).clip(RoundedCornerShape(14.dp)).background(Col.Surface2).padding(18.dp),
    ) {
        Text("Nueva versión ${Updater.display(r.version)}", color = Col.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(error ?: "Se descarga, se comprueba y se instala encima. La app se cerrará un momento.", color = if (error != null) Col.Error else Col.Sub,
            fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        val p = progress
        if (p != null) {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.2f))) {
                Box(Modifier.fillMaxWidth(p).fillMaxHeight().background(Color.White))
            }
        } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NButton("Actualizar", primary = true) {
                progress = 0f
                scope.launchCatching({ error = it; progress = null }) { Updater.install(r) { progress = it } }
            }
            NButton("Más tarde") { onClose() }
        }
    }
}

/** Lanza una corrutina y convierte cualquier error en un texto para el usuario. */
fun kotlinx.coroutines.CoroutineScope.launchCatching(onError: (String) -> Unit, block: suspend () -> Unit) =
    launch {
        try { block() } catch (t: Throwable) { onError(com.noirplus.desktop.data.friendlyError(t)) }
    }

/** Para que la lista se recargue cuando se pide desde Ajustes. */
fun reloadLists() = Repo.refresh()


/** Cambia entre pantalla completa y ventana (se recuerda para la próxima vez). */
fun toggleWindowMode() { Store.windowMode = if (Store.windowMode == "window") "full" else "window" }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun NavMini(icon: ImageVector, desc: String, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    // Al pasar el ratón sale una etiqueta pequeña con lo que hace
    androidx.compose.foundation.TooltipArea(tooltip = {
        Text(desc, color = Col.Text, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Col.Surface2).padding(horizontal = 8.dp, vertical = 4.dp))
    }, delayMillis = 400) { Box(
        Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = if (hovered) 0.14f else 0.06f))
            .hoverable(src).clickable(interactionSource = src, indication = null) { onClick() }.pointerHoverIcon(PointerIcon.Hand),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = Col.Text, modifier = Modifier.size(18.dp)) } }
}


/** Si Noir+ se cerró la última vez, se muestra el informe para copiarlo y enviarlo. */
@Composable
private fun CrashNotice() {
    val crash = remember { com.noirplus.desktop.data.ErrorLog.lastCrash(Store.lastCrashSeen) }
    var open by remember { mutableStateOf(crash != null) }
    if (!open || crash == null) return
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(620.dp).clip(RoundedCornerShape(16.dp)).background(Col.Surface2).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Noir+ se cerró la última vez", color = Col.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("Copia este informe y envíamelo para arreglarlo. No incluye tu usuario, contraseña ni servidor.", color = Col.Sub, fontSize = 13.sp)
            Text(crash.second.take(1500), color = Col.Sub, fontSize = 11.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                modifier = Modifier.heightIn(max = 260.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NButton("Copiar", primary = true) {
                    java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(crash.second), null)
                }
                NButton("Cerrar") { Store.lastCrashSeen = crash.first; open = false }
            }
        }
    }
}


/** Reproductor activo (a pantalla completa o minimizado en una esquina). */
object PlayerHost {
    var req by mutableStateOf<com.noirplus.desktop.data.PlayRequest?>(null)
        private set
    var mini by mutableStateOf(false)
    var session by mutableIntStateOf(0)
        private set
    fun open(r: com.noirplus.desktop.data.PlayRequest) {
        req = r; mini = false; session++
        // Para el panel: qué se está viendo en este aparato
        com.noirplus.desktop.data.DeviceGate.reportPlaying(
            when { r.isLive -> "Directo"; r.parent != null -> "Serie"; else -> "Película" },
            listOfNotNull(r.seriesName?.takeIf { it.isNotBlank() && !r.title.contains(it, true) }, r.title).joinToString(" · "))
    }
    fun close() {
        req = null; mini = false; com.noirplus.desktop.data.Sync.request(800)
        com.noirplus.desktop.data.DeviceGate.reportPlaying("", "")
    }
    var lastPush = 0L
    /** Lo pone el reproductor: guarda por dónde vas antes de cerrar Noir+. */
    var beforeExit: (() -> Unit)? = null
}

/** Cerrar Noir+: guarda lo que estabas viendo y lo sube al servidor (máx. 4 s) antes de salir. */
fun quitApp(): Nothing {
    runCatching { PlayerHost.beforeExit?.invoke() }
    com.noirplus.desktop.data.Sync.flush(4000)
    kotlin.system.exitProcess(0)
}
