package com.noirplus.tv.ui

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.noirplus.tv.data.Epg
import com.noirplus.tv.data.Item
import com.noirplus.tv.data.LiveIndex
import com.noirplus.tv.data.PlayRequest
import com.noirplus.tv.data.Progress
import com.noirplus.tv.data.Repo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Guarda por dónde vas (o que ya lo has terminado). Lo usan el reproductor y el vídeo en pequeño. */
internal fun saveProgressOf(c: PlayRequest, url: String, p: Long, d: Long) {
    if (c.isLive || c.isTest || d <= 0) return
    com.noirplus.tv.data.Seen.flush()
    val prefs = Repo.prefs
    // Visto al 95% o más = terminado: entra en "Recomendados para ti" y sale de "Continuar viendo"
    if (p > d * 0.95) { prefs.markWatched(c.parent ?: c.key); prefs.removeProgress(c.key) }
    else if (p > 15_000) prefs.saveProgress(Progress(c.key, c.title, c.image, url, p, d, System.currentTimeMillis(), c.parent))
}

/** Otro capítulo de la misma serie. */
internal fun episodeRequest(c: PlayRequest, i: Int): PlayRequest? {
    val src = Repo.source ?: return null
    val ep = c.episodes.getOrNull(i) ?: return null
    return c.copy(url = src.episodeUrl(ep), title = "${c.seriesName ?: ""} · T${ep.season} E${ep.number}", key = "EP:${ep.id}",
        image = ep.image ?: c.image, startMs = 0L, episodeIndex = i)
}

/**
 * Seguir viendo al salir del reproductor (tele). El reproductor no se corta: pasa de la pantalla completa
 * a este objeto, y de vuelta. Nunca hay dos vídeos a la vez (el proveedor puede dejar solo una conexión).
 */
@OptIn(UnstableApi::class)
object Mini {
    const val CORNER = "esquina"
    const val HERO = "portada"
    const val BACK = "fondo"
    const val BAR = "barra"
    const val OFF = "no"

    class Session(val exo: ExoPlayer, first: PlayRequest) {
        var req by mutableStateOf(first)
        internal var tries = 0
        internal var listener: Player.Listener? = null
    }

    val session = mutableStateOf<Session?>(null)
    val playing = mutableStateOf(true)
    val active: Boolean get() = session.value != null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun start(exo: ExoPlayer, req: PlayRequest) {
        close()
        val s = Session(exo, req)
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing.value = exo.playWhenReady }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { playing.value = playWhenReady }
            override fun onPlayerError(e: PlaybackException) {
                // Un corte pasajero se reintenta; si no hay manera, se cierra (y en pantalla completa se verá el motivo)
                if (s.tries++ < 3) scope.launch { delay(1500L * s.tries); if (session.value === s) { exo.prepare(); exo.playWhenReady = true } }
                else close()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) s.tries = 0
                if (state == Player.STATE_ENDED && !s.req.isLive) ended(s)
            }
        }
        s.listener = l
        exo.addListener(l)
        playing.value = exo.playWhenReady
        session.value = s
    }

    /** Fin del capítulo: pasa al siguiente (si está activado) o se cierra. */
    private fun ended(s: Session) {
        val c = s.req
        val prefs = Repo.prefs
        prefs.markWatched(c.parent ?: c.key)
        if (Sleep.atEnd.value) { Sleep.clear(); close(save = false); return }
        val n = if (c.episodeIndex >= 0) episodeRequest(c, c.episodeIndex + 1) else null
        if (n == null) { prefs.removeProgress(c.key); close(save = false); return }
        prefs.saveProgress(Progress(n.key, n.title, n.image, n.url, 0L, 0L, System.currentTimeMillis(), n.parent))
        if (!prefs.autoNext) { close(save = false); return }
        s.req = n
        s.exo.setMediaItem(MediaItem.fromUri(n.url))
        s.exo.prepare()
        s.exo.playWhenReady = true
    }

    fun save() { session.value?.let { saveProgressOf(it.req, it.req.url, it.exo.currentPosition, it.exo.duration) } }

    /** Se abre el reproductor: si es lo mismo que está en pequeño, se le pasa tal cual; si no, se suelta antes. */
    fun take(req: PlayRequest): Session? {
        val s = session.value ?: return null
        if (s.req.key != req.key || s.exo.playbackState == Player.STATE_IDLE) { close(); return null }
        s.listener?.let { s.exo.removeListener(it) }
        session.value = null
        return s
    }

    fun close(save: Boolean = true) {
        val s = session.value ?: return
        if (save) save()
        session.value = null
        s.listener?.let { s.exo.removeListener(it) }
        s.exo.release()
    }

    fun toggle() { session.value?.exo?.let { it.playWhenReady = !it.playWhenReady } }

    fun expand(nav: Nav, mem: FocusMemory) {
        val s = session.value ?: return
        mem.restore = false
        nav.push(Screen.Player(s.req))
    }

    /** Dónde se ve ahora: la portada y el fondo solo existen en la pantalla principal; en lo demás, en la esquina. */
    fun place(nav: Nav): String? {
        if (!active || nav.top is Screen.Player) return null
        val main = nav.top == Screen.Main
        return when (Repo.prefs.miniMode) {
            HERO -> if (main && TvTabs.shown.value == Tab.HOME) HERO else CORNER
            BACK -> if (main) BACK else CORNER
            BAR -> BAR
            else -> CORNER
        }
    }
}

/** La imagen del vídeo, sin controles. Al cambiar de sitio se engancha sola a la nueva. */
@OptIn(UnstableApi::class)
@Composable
internal fun MiniVideo(s: Mini.Session, modifier: Modifier, crop: Boolean = false, subs: Boolean = false) {
    key(s) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    keepScreenOn = true
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    setKeepContentOnPlayerReset(true)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    if (!subs) subtitleView?.visibility = android.view.View.GONE
                    resizeMode = if (crop) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                    player = s.exo
                }
            },
            onRelease = { it.player = null },
            modifier = modifier,
        )
    }
}

internal class MiniInfo(val title: String, val sub: String, val progress: Float?, val live: Boolean)

@Composable
internal fun miniInfo(s: Mini.Session): MiniInfo {
    val r = s.req
    var now by remember(r.key) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(r.key) { while (true) { delay(5000); now = System.currentTimeMillis() } }
    if (r.isLive) {
        LaunchedEffect(Unit) { runCatching { Epg.ensure() } }
        val v = Epg.version.intValue
        val chan = remember(r.key, v) { LiveIndex.current?.channelOf(r.key)?.let { Epg.of(it) } }
        val p = chan?.at(now)
        return MiniInfo(r.title, p?.title ?: "", p?.progress(now), true)
    }
    val d = remember(now, r.key) { s.exo.duration.takeIf { it > 0 } ?: 0L }
    val p = remember(now, r.key) { s.exo.currentPosition }
    val left = ((d - p) / 60_000L).toInt()
    val name = r.seriesName?.takeIf { it.isNotBlank() && r.title.startsWith(it) }
    val ep = name?.let { r.title.removePrefix(it).trim(' ', '·') }
    return MiniInfo(name ?: r.title, listOfNotNull(ep?.takeIf { it.isNotBlank() }, if (d > 0) (if (left < 1) "Queda menos de 1 min" else "Quedan $left min") else null).joinToString("  ·  "),
        if (d > 0) p.toFloat() / d else null, false)
}

@Composable
internal fun LiveTag(text: String = "DIRECTO") =
    Text(text, color = Color.White, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFFE5383B)).padding(horizontal = 6.dp, vertical = 2.dp))

@Composable
internal fun MiniBar(p: Float?, modifier: Modifier = Modifier, on: Color = Color.White) {
    if (p == null) return
    Box(modifier.height(3.dp).clip(RoundedCornerShape(50)).background(on.copy(alpha = 0.25f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(p.coerceIn(0f, 1f)).background(on))
    }
}

/** Capa del vídeo en pequeño (esquina y barra) y lo que hace falta mientras hay algo puesto. */
@Composable
internal fun MiniLayer() {
    val s = Mini.session.value ?: return
    val nav = LocalNav.current
    val r = s.req
    if (nav.top !is Screen.Player) {
        // Para el panel y para no medir canales ni actualizar listas mientras se ve algo
        DisposableEffect(r.key) {
            com.noirplus.tv.data.DeviceGate.reportPlaying(when { r.isLive -> "Directo"; r.parent != null || r.episodes.isNotEmpty() -> "Serie"; else -> "Película" }, r.title)
            com.noirplus.tv.data.LiveSpeed.paused = true
            onDispose {
                if (nav.top !is Screen.Player) {
                    com.noirplus.tv.data.DeviceGate.reportPlaying("", "")
                    com.noirplus.tv.data.LiveSpeed.paused = false
                }
            }
        }
    }
    LaunchedEffect(s) { while (true) { delay(15_000); Mini.save() } }
    LaunchedEffect(s) { while (true) { delay(1000); if (nav.top !is Screen.Player && s.exo.isPlaying) com.noirplus.tv.data.Seen.tick(s.req, s.exo.currentPosition, s.exo.duration) } }
    // Al elegir perfil o quitar la cuenta, se cierra
    val gate = ProfileGate.open.value
    LaunchedEffect(gate, nav.top == Screen.Setup) { if (gate || nav.top == Screen.Setup) Mini.close() }
    // Con Home, un tráiler o la tele apagada: se guarda y se suelta la conexión
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) Mini.close() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    Repo.prefs.changes.intValue
    when (Mini.place(nav)) {
        Mini.CORNER -> MiniCorner(s)
        Mini.BAR -> MiniBottomBar(s)
    }
}

private val Frame = Color(0xFF26262B)

/**
 * Marco con esquinas redondeadas. El vídeo va en su propia capa y no se puede recortar en redondo:
 * se tapan sus esquinas con el color del marco.
 */
@Composable
private fun Framed(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.background(Frame, RoundedCornerShape(10.dp)).padding(3.dp)) {
        content()
        Canvas(Modifier.matchParentSize()) {
            val k = CornerRadius(8.dp.toPx())
            drawPath(Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(Offset.Zero, Size(size.width, size.height)))
                addRoundRect(RoundRect(Rect(Offset.Zero, Size(size.width, size.height)), k))
            }, Frame)
        }
    }
}

@Composable
private fun MiniCorner(s: Mini.Session) {
    val info = miniInfo(s)
    // El título se ve unos segundos y luego deja la imagen limpia
    var label by remember { mutableStateOf(true) }
    val on = Mini.playing.value
    LaunchedEffect(s.req.key, on) { label = true; if (on) { delay(7000); label = false } }
    val a by animateFloatAsState(if (label) 1f else 0f, tween(350), label = "mini")
    Box(Modifier.fillMaxSize().padding(end = 28.dp, bottom = 26.dp), contentAlignment = Alignment.BottomEnd) {
        Framed(Modifier.size(342.dp, 195.dp)) {
            MiniVideo(s, Modifier.fillMaxSize(), subs = true)
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().graphicsLayer { alpha = a }
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)))).padding(start = 12.dp, end = 12.dp, top = 26.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (info.live) { LiveTag(); Spacer(Modifier.width(8.dp)) }
                    Text(info.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(if (on) info.sub.ifBlank { "Mantén Atrás para cerrarlo" } else "En pausa", color = Color(0xFFD5D5DA), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
                MiniBar(info.progress, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun MiniBottomBar(s: Mini.Session) {
    val nav = LocalNav.current
    val mem = LocalFocusMemory.current
    val info = miniInfo(s)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(150.dp).background(Brush.verticalGradient(0f to Color.Transparent, 0.7f to Color.Black)))
        // Empieza donde acaba el menú abierto, para no taparlo
        Row(Modifier.align(Alignment.BottomEnd).padding(start = 240.dp, end = 28.dp, bottom = 20.dp).fillMaxWidth().height(90.dp)
            .background(Color(0xFF1B1B1F), RoundedCornerShape(16.dp)).padding(start = 9.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Framed(Modifier.size(130.dp, 75.dp)) { MiniVideo(s, Modifier.fillMaxSize()) }
            Column(Modifier.weight(1f).padding(horizontal = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (info.live) { LiveTag(); Spacer(Modifier.width(8.dp)) }
                    Text(info.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(if (Mini.playing.value) info.sub.ifBlank { "Mantén Atrás para cerrarlo" } else "En pausa", color = Color(0xFFA0A0A8), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
                MiniBar(info.progress, Modifier.fillMaxWidth())
            }
            Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RoundBtn(if (Mini.playing.value) SetIcons.Pause else SetIcons.Play, "Pausa") { Mini.toggle() }
                RoundBtn(SetIcons.Expand, "Pantalla completa") { Mini.expand(nav, mem) }
                RoundBtn(SetIcons.Close, "Cerrar el vídeo") { Mini.close() }
            }
        }
    }
}

@Composable
private fun RoundBtn(icon: ImageVector, label: String, onClick: () -> Unit) {
    Focusable(Modifier.size(44.dp), shape = RoundedCornerShape(50), focusScale = 1f, onClick = onClick) { f ->
        Box(Modifier.fillMaxSize().background(if (f) Color.White else Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = if (f) Color.Black else Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

// ───────────── En la portada de Inicio ─────────────

@Composable
internal fun BoxScope.MiniHeroVideo(s: Mini.Session) {
    MiniVideo(s, Modifier.align(Alignment.TopEnd).fillMaxWidth(0.76f).aspectRatio(16f / 9f), crop = true, subs = true)
    Box(Modifier.matchParentSize()
        .background(Brush.horizontalGradient(0f to Color.Black, 0.245f to Color.Black, 0.40f to Color.Black.copy(alpha = 0.62f), 0.66f to Color.Transparent))
        .background(Brush.verticalGradient(0.46f to Color.Transparent, 0.62f to Color.Black.copy(alpha = 0.62f), 0.755f to Color.Black)))
}

@Composable
internal fun MiniHeroText(s: Mini.Session) {
    val i = miniInfo(s)
    val big = if (i.live && i.sub.isNotBlank()) i.sub else i.title
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
            if (i.live) { LiveTag(); Spacer(Modifier.width(9.dp)) }
            Text("Sigues viendo" + if (i.live) " ${i.title}" else "", color = Color(0xFFD5D5DA), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(big, color = Col.Text, fontFamily = InterDisplay, fontSize = 40.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!i.live) Text(i.sub, color = Color(0xFFD5D5DA), fontSize = 15.sp, maxLines = 1, modifier = Modifier.padding(top = 10.dp))
        MiniBar(i.progress, Modifier.padding(top = 14.dp).width(270.dp))
    }
}

@Composable
internal fun MiniHeroActions() {
    val nav = LocalNav.current
    val mem = LocalFocusMemory.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HeroButton("Pantalla completa", "mini-full") { Mini.expand(nav, mem) }
        HeroButton("Cerrar", "mini-close") { Mini.close() }
    }
}

// ───────────── De fondo ─────────────

/** El vídeo a pantalla completa detrás de las secciones, oscurecido para que se lean. */
@Composable
internal fun MiniBackdrop(s: Mini.Session) {
    Box(Modifier.fillMaxSize()) {
        MiniVideo(s, Modifier.fillMaxSize(), crop = true)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.78f)))
    }
}

private val PeekTabs = listOf(Tab.MYLIST, Tab.SEARCH, Tab.HOME, Tab.SERIES, Tab.MOVIES, Tab.LIVE, Tab.UPCOMING)

/**
 * «De fondo»: al pulsar Atrás en el reproductor, el vídeo sigue entero y encima salen el menú y, abajo,
 * los otros canales (o los otros capítulos de la serie).
 */
@Composable
internal fun PeekOverlay(req: PlayRequest, channels: List<Item>, index: Int, number: (Int) -> Int,
                         onChannel: (Int) -> Unit, onEpisode: (Int) -> Unit, onTab: (Tab) -> Unit, onResume: () -> Unit) {
    val live = req.isLive
    val count = if (live) channels.size else req.episodes.size
    val cur = if (live) index else req.episodeIndex
    val row = count > 1 && cur in 0 until count
    val firstFr = remember { FocusRequester() }
    val level = animLevel()
    var shown by remember { mutableStateOf(level == 0) }
    val a by animateFloatAsState(if (shown) 1f else 0f, tween(220), label = "peek")
    LaunchedEffect(Unit) {
        shown = true
        repeat(20) { delay(40); if (runCatching { firstFr.requestFocus() }.isSuccess) return@LaunchedEffect }
    }
    if (live) LaunchedEffect(Unit) { runCatching { Epg.ensure() } }
    val v = Epg.version.intValue
    val now = remember { System.currentTimeMillis() }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = a }.focusGroup()) {
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.93f), 0.20f to Color.Black.copy(alpha = 0.74f), 0.46f to Color.Transparent))
            .background(Brush.verticalGradient(0.55f to Color.Transparent, 0.78f to Color.Black.copy(alpha = 0.66f), 1f to Color.Black.copy(alpha = 0.93f))))
        Column(Modifier.align(Alignment.CenterStart).padding(start = 16.dp, bottom = 60.dp).width(222.dp)) {
            PeekItem("Seguir viendo", SetIcons.Expand, if (row) Modifier else Modifier.focusRequester(firstFr), onResume)
            Spacer(Modifier.height(12.dp))
            PeekTabs.forEach { t -> PeekItem(t.label, menuIcon(t), Modifier) { onTab(t) } }
        }
        if (row) Column(Modifier.align(Alignment.BottomStart).padding(start = 270.dp, bottom = 34.dp)) {
            Text(if (live) "Canales" else "Capítulos", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 12.dp))
            val state = rememberLazyListState((cur - 1).coerceAtLeast(0))
            LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 40.dp)) {
                items(count) { i ->
                    val here = i == cur
                    val prog = if (!live) null else remember(channels[i].key, v) { LiveIndex.current?.channelOf(channels[i].key)?.let { Epg.of(it) }?.at(now) }
                    val title = if (live) channels[i].name else req.episodes[i].let { "T${it.season} E${it.number}" }
                    val sub = if (live) prog?.title ?: "" else req.episodes[i].title
                    Focusable(Modifier.size(206.dp, 84.dp), shape = RoundedCornerShape(13.dp), focusScale = 1f, focusRequester = if (here) firstFr else null,
                        onClick = { if (here) onResume() else if (live) onChannel(i) else onEpisode(i) }) { f ->
                        val ink = if (f) Color.Black else Color.White
                        Column(Modifier.fillMaxSize().background(if (f) Color.White else Color(0xE61C1C1F)).padding(horizontal = 14.dp, vertical = 11.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(title, color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (here) LiveTag("VIENDO") else if (live) Text("${number(i)}", color = ink.copy(alpha = 0.6f), fontSize = 13.sp)
                            }
                            Text(sub, color = ink.copy(alpha = 0.72f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                            Spacer(Modifier.weight(1f))
                            MiniBar(prog?.progress(now), Modifier.fillMaxWidth(), on = ink)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeekItem(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Focusable(modifier.fillMaxWidth().height(44.dp), shape = RoundedCornerShape(12.dp), focusScale = 1f, onClick = onClick) { f ->
        Row(Modifier.fillMaxSize().background(if (f) Color.White else Color.Transparent).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = if (f) Color.Black else Color.White, modifier = Modifier.size(21.dp))
            Text(label, color = if (f) Color.Black else Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = 16.dp))
        }
    }
}
