package com.noirplus.tv.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.tv.data.Updater
import kotlinx.coroutines.launch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.noirplus.tv.data.Item
import com.noirplus.tv.data.Kind
import com.noirplus.tv.data.PlayRequest
import com.noirplus.tv.data.Repo
import kotlinx.coroutines.delay

sealed interface Screen {
    data object Setup : Screen
    data object Main : Screen
    data object Welcome : Screen
    data object Folders : Screen
    data class Detail(val item: Item) : Screen
    data class Player(val req: PlayRequest) : Screen
    data class Category(val kind: Kind, val cat: com.noirplus.tv.data.Category, val search: Boolean = false) : Screen
    /** Lo que tienes de un actor o director. */
    data class Person(val id: String?, val name: String) : Screen
    /** Ficha de un estreno de «Próximos» (aunque tu proveedor aún no lo tenga). */
    data class UpInfo(val up: com.noirplus.tv.data.Upcoming.Up) : Screen
}

class Nav(initial: Screen) {
    val stack = mutableStateListOf(initial)
    val top: Screen get() = stack.last()

    fun push(s: Screen) {
        stack.add(s)
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    fun reset(s: Screen) {
        stack.clear()
        stack.add(s)
    }
}

val LocalNav = staticCompositionLocalOf<Nav> { error("Nav no disponible") }

private fun keyOf(s: Screen): String = when (s) {
    Screen.Setup -> "setup"
    Screen.Main -> "main"
    Screen.Welcome -> "welcome"
    Screen.Folders -> "folders"
    is Screen.Detail -> "detail:" + s.item.key
    is Screen.Player -> "player:" + s.req.key
    is Screen.Category -> "cat:" + s.kind.name + ":" + s.cat.id
    is Screen.Person -> "person:" + s.name
    is Screen.UpInfo -> "up:" + s.up.type + ":" + s.up.id
}

@Composable
fun App() {
    val nav = remember {
        // Si veníamos de ver un tráiler y la tele cerró la app, se vuelve a donde estabas
        val back = if (Repo.prefs.hasAccount()) ResumePoint.take() else null
        // Volviendo de un tráiler no se vuelve a preguntar quién está viendo
        if (back != null) ProfileGate.asked = true
        // Sin pantalla de saludo: se entra directo al inicio
        if (Repo.prefs.hasAccount()) Repo.prefs.lastVisit = System.currentTimeMillis()
        Nav(back?.first() ?: if (Repo.prefs.hasAccount()) Screen.Main else Screen.Setup).also { n ->
            back?.drop(1)?.forEach { n.push(it) }
            ResumePoint.nav = n
        }
    }
    val mem = remember { FocusMemory() }
    val holder = rememberSaveableStateHolder()
    val ctx = LocalContext.current
    val isTv = remember { isTvDevice(ctx) }
    val conf = LocalConfiguration.current
    val dims = when {
        isTv -> TvDims
        // Móvil también en horizontal (antes en horizontal pasaba al diseño de tableta y se cortaba)
        conf.smallestScreenWidthDp < 600 -> PhoneDims
        else -> TabletDims
    }
    val base = LocalDensity.current
    val density = if (isTv) Density(base.density * TV_SCALE, base.fontScale) else base

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Col.Accent,
            background = Col.Bg,
            surface = Col.Surface,
            onSurface = Col.Text,
            onBackground = Col.Text,
        ),
        typography = interTypography(),
    ) {
        Box(Modifier.fillMaxSize().onFocusChanged { mem.any = it.hasFocus }) {
        CompositionLocalProvider(
            LocalNav provides nav,
            LocalFocusMemory provides mem,
            LocalDims provides dims,
            LocalDensity provides density,
        ) {
            val top = nav.top
            mem.screen = keyOf(top)
            // Permiso por aparato (se comprueba al abrir y al volver a la app)
            val gate = com.noirplus.tv.data.DeviceGate.state.value
            LaunchedEffect(Repo.resumeCount.intValue) { com.noirplus.tv.data.DeviceGate.check() }
            if (gate != com.noirplus.tv.data.DeviceGate.State.ALLOWED) { LaunchedEffect(Unit) { Mini.close() }; GateScreen(gate); return@CompositionLocalProvider }
            BackHandler(enabled = nav.stack.size > 1) {
                mem.restore = true
                nav.pop()
            }
            RateHost {
            AnimatedContent(
                targetState = top,
                contentKey = { keyOf(it) },
                // En la tele: cambio de pantalla directo, sin fundidos
                transitionSpec = {
                    if (dims.tv) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    else fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(140))
                },
                modifier = Modifier.fillMaxSize().background(Col.Bg),
                label = "screens",
            ) { screen ->
                // Móvil: la barra de abajo está siempre (menos en el reproductor, el saludo y la configuración)
                val withBar = dims.compact && (screen is Screen.Detail || screen is Screen.UpInfo || screen is Screen.Person || screen is Screen.Category || screen == Screen.Folders)
                androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().background(Col.Bg)) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        holder.SaveableStateProvider(keyOf(screen)) {
                            when (screen) {
                                Screen.Setup -> SetupScreen()
                                Screen.Main -> MainScreen()
                                Screen.Welcome -> WelcomeScreen()
                                Screen.Folders -> FoldersScreen()
                                is Screen.Detail -> DetailScreen(screen.item)
                                is Screen.Player -> PlayerScreen(screen.req)
                                is Screen.Category -> CategoryScreen(screen.kind, screen.cat, screen.search)
                                is Screen.Person -> PersonScreen(screen.id, screen.name)
                                is Screen.UpInfo -> UpcomingInfoScreen(screen.up)
                            }
                        }
                    }
                    if (withBar) PhoneBottomBar()
                }
            }
            // Tele: lo que sigues viendo, en pequeño
            if (dims.tv) { MiniLayer(); TvOverlay.content.value?.invoke() }
            }
            // Apagado automático por tiempo: para el vídeo entero o el que va en pequeño
            val sleepAt = Sleep.at.longValue
            LaunchedEffect(sleepAt) {
                if (sleepAt == 0L) return@LaunchedEffect
                while (System.currentTimeMillis() < sleepAt) delay(1000)
                if (nav.top is Screen.Player) Sleep.fire() else { Sleep.clear(); Mini.close() }
            }
            LaunchedEffect(top) {
                delay(1500)
                mem.restore = false
            }
            // Cuenta enviada desde el panel de la web: se pide confirmación antes de activarla
            // Mensaje enviado desde el panel (no encima del reproductor: se enseña al salir de él)
            if (top !is Screen.Player) com.noirplus.tv.data.DeviceGate.message.value?.let { PanelMessageDialog(it) }
            // Panel: mientras la app está a la vista, avisa cada 4 minutos de que sigue en uso (y de si está reproduciendo)
            LaunchedEffect(Unit) {
                while (true) {
                    delay(4 * 60_000L)
                    if (com.noirplus.tv.data.DeviceGate.foreground) runCatching { com.noirplus.tv.data.DeviceGate.check() }
                }
            }
            // Al abrir o volver: si el servidor no responde, se prueba solo con los otros del proveedor
            LaunchedEffect(Repo.resumeCount.intValue) { runCatching { Repo.checkServer() } }
            Repo.serverNotice.value?.let { msg ->
                LaunchedEffect(msg) { delay(7000); Repo.serverNotice.value = null }
                Box(Modifier.fillMaxSize().padding(bottom = 40.dp), contentAlignment = Alignment.BottomCenter) {
                    Text(msg, color = Color.White, fontSize = 15.sp,
                        modifier = Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xE61E1E22)).padding(horizontal = 20.dp, vertical = 12.dp))
                }
            }
            // Sin cuenta todavía: se pregunta al panel cada 15 s por si le asignas una
            LaunchedEffect(Repo.resumeCount.intValue) {
                while (!Repo.prefs.hasAccount()) { delay(15_000); com.noirplus.tv.data.DeviceGate.check() }
            }
            if (top == Screen.Main) UpdateNotice()
            if (top == Screen.Main) DevPendingNotice()
            // Listas: se actualizan cada vez que se abre la app o se vuelve a ella, y luego cada 30 minutos
            val resumes = Repo.resumeCount.intValue
            LaunchedEffect(resumes) {
                // En la tele se espera un poco más: primero salen las filas con lo guardado y luego se actualizan las listas
                Repo.justOpened = true
                delay(if (isTv) 12_000 else 5000)
                while (true) {
                    try { Repo.autoRefreshIfDue() } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Throwable) { }
                    // Si estabas viendo algo no se ha podido: se mira más a menudo, para hacerlo en cuanto salgas
                    delay(if (Repo.justOpened) 30_000L else 5 * 60_000L)
                }
            }
            // Tele: aviso pequeño, sin quitar el mando de donde esté
            Repo.listNotice.value?.let { msg ->
                LaunchedEffect(msg) { if (!msg.endsWith("…")) { delay(6000); Repo.listNotice.value = null } }
                if (dims.tv && top !is Screen.Player && top != Screen.Welcome && top != Screen.Setup)
                    Box(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 22.dp), contentAlignment = if (Mini.active) Alignment.TopEnd else Alignment.BottomEnd) {
                        Text(msg, color = Color.White, fontSize = 13.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xE61E1E22)).padding(horizontal = 16.dp, vertical = 9.dp))
                    }
            }
            // «Continuar viendo» elegido en la pantalla de inicio de la tele (si no hay que elegir antes el perfil)
            val pending = com.noirplus.tv.MainActivity.pendingPlay.value
            LaunchedEffect(pending, ProfileGate.open.value) {
                val key = pending ?: return@LaunchedEffect
                if (ProfileGate.open.value || !Repo.prefs.hasAccount()) return@LaunchedEffect
                com.noirplus.tv.MainActivity.pendingPlay.value = null
                val p = Repo.prefs.progress(key) ?: return@LaunchedEffect
                nav.reset(Screen.Main)
                nav.push(Screen.Player(PlayRequest(url = p.url, title = p.title, key = p.key, image = p.image, isLive = false,
                    startMs = p.position, parent = p.parent, askResume = false)))
            }
            if (Repo.prefs.hasAccount() && !ProfileGate.open.value) ProgramNotice(inPlayer = top is Screen.Player)
            // Al salir del reproductor se pone al día la fila de la pantalla de inicio de la tele
            LaunchedEffect(top is Screen.Player, Repo.prefs.watchNext, Repo.prefs.profileId) {
                if (top !is Screen.Player) { delay(1500); com.noirplus.tv.data.WatchNext.sync(ctx) }
            }
            if (top == Screen.Main) WhatsNewAfterUpdate()
            if (top == Screen.Main) NewEpisodeNotice()
            CrashNotice()
            // Varios perfiles: al abrir la app se elige quién está viendo
            // (también al volver a la app tras más de 15 min fuera; no si se estaba viendo algo)
            LaunchedEffect(top == Screen.Main) {
                if (top == Screen.Main && !ProfileGate.asked && Repo.prefs.hasAccount() && Repo.prefs.profiles().size > 1) ProfileGate.open.value = true
                if (top == Screen.Main) ProfileGate.asked = true
            }
            val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
            androidx.compose.runtime.DisposableEffect(owner) {
                var stoppedAt = 0L
                val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
                    when (e) {
                        androidx.lifecycle.Lifecycle.Event.ON_STOP -> stoppedAt = System.currentTimeMillis()
                        androidx.lifecycle.Lifecycle.Event.ON_START -> {
                            if (stoppedAt > 0 && System.currentTimeMillis() - stoppedAt > 15 * 60_000L && Repo.prefs.hasAccount() &&
                                Repo.prefs.profiles().size > 1 && nav.top !is Screen.Player) ProfileGate.open.value = true
                        }
                        else -> {}
                    }
                }
                owner.lifecycle.addObserver(obs)
                onDispose { owner.lifecycle.removeObserver(obs) }
            }
            if (ProfileGate.open.value && Repo.prefs.hasAccount()) WhoIsWatching {
                ProfileGate.asked = true; ProfileGate.open.value = false
                // Si el usuario elegido aún no tiene lista, lleva a la pantalla de alta para meter sus datos.
                if (!Repo.prefs.hasAccount()) nav.reset(Screen.Setup)
            }
        }
        }
    }
}

/** Actualización: se comprueba al abrir, se descarga sola en segundo plano y queda lista para instalar. */
private object UpdateCheck {
    var checkedAt = 0L
    var release: Updater.Release? = null
    var file: java.io.File? = null
}

@Composable
private fun UpdateNotice() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var rel by remember { mutableStateOf(UpdateCheck.release) }
    var ready by remember { mutableStateOf(UpdateCheck.file) }
    var visible by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf<String?>(null) }
    val installFr = remember { FocusRequester() }
    // Se mira al abrir y cada vez que la app vuelve a primer plano (la tele casi nunca cierra la app del todo)
    val resume = Repo.resumeCount.intValue
    LaunchedEffect(resume) {
        if (System.currentTimeMillis() - UpdateCheck.checkedAt > 20 * 60_000L) {
            UpdateCheck.checkedAt = System.currentTimeMillis()
            delay(1500)
            val r = Updater.latest()
            if (r != null && r.versionCode > Updater.currentCode) {
                UpdateCheck.release = r
                rel = r
                // Descarga en segundo plano (comprobada con su huella SHA-256)
                val f = runCatching { Updater.download(ctx, r) { } }.getOrNull()
                UpdateCheck.file = f
                ready = f
            }
        }
    }
    val r = rel ?: return
    val f = ready
    if (!visible || f == null) return
    // En la tele, el botón «Instalar» queda seleccionado: basta con pulsar OK
    LaunchedEffect(f) {
        delay(300)
        runCatching { installFr.requestFocus() }
    }
    val dims = LocalDims.current
    val pending by androidx.compose.runtime.produceState<List<String>>(emptyList(), r.versionCode) {
        value = forDevice(Updater.changelog().filter { it.code in (Updater.currentCode + 1)..r.versionCode }.flatMap { it.items }, dims.tv)
    }
    val notes: @Composable () -> Unit = {
        Text("Nueva versión lista", color = Col.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(status ?: "${r.name} · ya descargada", color = Col.Sub, fontSize = 12.sp)
        pending.take(3).forEach { Text("• $it", color = Col.Text, fontSize = 12.sp, maxLines = 2, modifier = Modifier.padding(top = 3.dp)) }
        if (pending.size > 3) Text("y ${pending.size - 3} más (Ajustes → Actualizaciones → Novedades)", color = Col.Sub, fontSize = 11.sp)
    }
    val install = {
        status = if (Updater.install(ctx, f)) "Abriendo el instalador…" else "Permite «Instalar apps desconocidas» y vuelve a pulsar"
    }
    if (dims.compact) {
        // Móvil: tarjeta a lo ancho, con ✕ y los botones debajo (antes «Luego» se salía de la pantalla)
        Box(Modifier.fillMaxSize().windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing),
            contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier.padding(start = 12.dp, end = 12.dp, bottom = 96.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp)).background(Col.Surface2.copy(alpha = 0.98f)).padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) { notes() }
                    Text("✕", color = Col.Sub, fontSize = 18.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { visible = false }.padding(6.dp))
                }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    ActionButton("Luego", key = "upd-later") { visible = false }
                    ActionButton("Instalar", primary = true, key = "upd-install", focusRequester = installFr) { install() }
                }
            }
        }
        return
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 24.dp)
                .clip(RoundedCornerShape(14.dp)).background(Col.Surface2.copy(alpha = 0.97f)).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.padding(end = 14.dp).widthIn(max = 340.dp)) { notes() }
            ActionButton("Instalar", primary = true, key = "upd-install", focusRequester = installFr) { install() }
            Spacer(Modifier.width(8.dp))
            ActionButton("Luego", key = "upd-later") { visible = false }
        }
    }
}

/**
 * Novedades de este aparato: en la tele no salen las del móvil y al revés, y se quita la etiqueta
 * («Tele:», «Móvil:») porque ya se sabe dónde estás.
 */
fun forDevice(items: List<String>, tv: Boolean): List<String> {
    val mine = if (tv) listOf("tele", "tv", "televisión") else listOf("móvil", "movil", "teléfono")
    val other = if (tv) listOf("móvil", "movil", "teléfono") else listOf("tele", "tv", "televisión")
    return items.mapNotNull { line ->
        val head = line.substringBefore(":", "").trim()
        val parts = head.split(Regex("""\s*(,|/|\by\b)\s*""")).map { it.trim() }.filter { it.isNotEmpty() }
        val low = parts.map { it.lowercase() }
        when {
            head.isEmpty() || head.length > 30 || low.none { it in mine || it in other } -> line
            low.any { it in mine } -> {
                val rest = parts.filter { it.lowercase() !in mine && it.lowercase() !in other }
                val body = line.substringAfter(":").trim()
                if (rest.isEmpty()) body.replaceFirstChar { it.uppercase() } else rest.joinToString(", ") + ": " + body
            }
            else -> null
        }
    }
}


/**
 * Si la app se cerró sola la última vez, al abrirla se muestra el error para poder copiarlo o enviarlo
 * (aunque no se pueda llegar a Ajustes).
 */
@Composable
private fun CrashNotice() {
    val ctx = LocalContext.current
    val crash = remember { com.noirplus.tv.data.ErrorLog.lastCrash(Repo.prefs.lastCrashSeen) }
    var open by remember { mutableStateOf(crash != null) }
    if (!open || crash == null) return
    fun close() { Repo.prefs.lastCrashSeen = crash.first; open = false }
    val firstFr = remember { FocusRequester() }
    // En la tele hay que poner el foco en un botón al abrir, si no el mando no llega a Compartir/Copiar/Cerrar.
    LaunchedEffect(Unit) { delay(150); runCatching { firstFr.requestFocus() } }
    BackHandler { close() }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(20.dp).widthIn(max = 520.dp).clip(RoundedCornerShape(16.dp)).background(Col.Surface2).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Noir+ se cerró la última vez", color = Col.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text("Envía este informe para arreglarlo. No incluye tu usuario, contraseña ni servidor.", color = Col.Sub, fontSize = 13.sp)
            Text(crash.second.take(900), color = Col.Sub, fontSize = 10.sp, lineHeight = 13.sp,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                modifier = Modifier.heightIn(max = 220.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("Compartir", primary = true, key = "crash-share", focusRequester = firstFr) {
                    val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_SUBJECT, "Noir+ · error")
                        .putExtra(android.content.Intent.EXTRA_TEXT, crash.second)
                    runCatching { ctx.startActivity(android.content.Intent.createChooser(i, "Enviar informe").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                ActionButton("Copiar", key = "crash-copy") {
                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Noir+ error", crash.second))
                    android.widget.Toast.makeText(ctx, "Copiado", android.widget.Toast.LENGTH_SHORT).show()
                }
                ActionButton("Cerrar", key = "crash-close") { close() }
            }
        }
    }
}
