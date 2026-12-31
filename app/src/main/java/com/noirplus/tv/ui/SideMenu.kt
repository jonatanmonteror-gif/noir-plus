package com.noirplus.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.tv.data.Repo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ancho del menú recogido (solo iconos). */
private val RAIL = 66.dp
private val ITEM_W = 214.dp
private const val PROFILE = -1
private const val WATCH = -2

/**
 * Pantalla principal de la tele: menú lateral recogido en iconos y el contenido al lado.
 *
 * Con el mando:
 *  - Izquierda desde lo primero de una fila, o Atrás desde cualquier sitio: abre el menú.
 *  - Arriba / abajo: se mueve por el menú sin cambiar de sección. OK: entra. Derecha: vuelve a donde estabas.
 *  - Atrás con el menú abierto: va a Inicio y, en Inicio, avisa antes de salir.
 * Mientras está recogido, el menú no puede recibir el foco: es imposible caer en él sin querer.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvMain(content: @Composable (Tab) -> Unit) {
    val mem = LocalFocusMemory.current
    val prefs = Repo.prefs
    val level = animLevel()
    val scope = rememberCoroutineScope()
    val fm = LocalFocusManager.current
    val ctx = LocalContext.current
    val nav = LocalNav.current
    var tab by TvTabs.tab
    var shown by TvTabs.shown
    LaunchedEffect(tab) { shown = tab }

    val ch = prefs.changes.intValue
    LaunchedEffect(ch) { if (tab == Tab.GUIDE && !prefs.guideEnabled) tab = Tab.HOME }
    val multi = remember(ch) { prefs.profiles().size > 1 }
    val watching = Mini.active
    val entries: List<Int> = remember(ch, multi, watching) {
        val myOn = prefs.myContentOn && prefs.myContentUrl.isNotBlank() && prefs.profile.myContent
        (if (watching) listOf(WATCH) else emptyList()) + (if (multi) listOf(PROFILE) else emptyList()) + listOfNotNull(
            Tab.MYLIST, Tab.SEARCH, Tab.HOME, Tab.SERIES, Tab.MOVIES, Tab.LIVE, Tab.GUIDE.takeIf { prefs.guideEnabled },
            Tab.UPCOMING, Tab.MYCONTENT.takeIf { myOn }, Tab.SETTINGS,
        ).map { it.ordinal }
    }
    val frs = remember { HashMap<Int, FocusRequester>() }
    fun fr(e: Int) = frs.getOrPut(e) { FocusRequester() }

    var open by remember { mutableStateOf(false) }      // a la vista
    var menuOn by remember { mutableStateOf(false) }    // puede tener el foco
    var menuFocus by remember { mutableStateOf(false) }
    var contentFocus by remember { mutableStateOf(false) }
    var back by remember { mutableStateOf<FocusRequester?>(null) }
    val contentFr = remember { FocusRequester() }
    // Sube cada vez que hay que llevar el foco al contenido (se insiste hasta que haya algo donde ponerlo)
    var seek by remember { mutableIntStateOf(0) }

    fun focusMenu(e: Int) {
        menuOn = true; open = true
        scope.launch {
            repeat(30) {
                withFrameNanos { }
                runCatching { fr(e).requestFocus() }
                if (menuFocus) return@launch
            }
        }
    }
    fun openMenu(toTop: Boolean) {
        back = mem.lastFr
        if (toTop) { TvTabs.toTop.intValue++; back = null }
        focusMenu(tab.ordinal)
    }
    fun closeMenu() {
        open = false
        runCatching { back?.requestFocus() }
        back = null
        if (contentFocus) menuOn = false else seek++
    }
    // Panel de ajustes rápidos: se abre encima y, al cerrarlo, vuelves a donde estabas
    var panel by remember { mutableStateOf(false) }
    fun closePanel(page: String? = null) {
        panel = false
        if (page != null) { back = null; TvSettingsNav.page.value = page; TvSettingsNav.entry.intValue++; tab = Tab.SETTINGS; shown = Tab.SETTINGS; seek++; return }
        scope.launch {
            withFrameNanos { }; withFrameNanos { }
            if (!ProfileGate.open.value) runCatching { back?.requestFocus() }
            back = null
            if (!contentFocus && !ProfileGate.open.value) seek++
        }
    }
    fun select(e: Int) {
        if (e == PROFILE) { ProfileGate.open.value = true; return }
        if (e == WATCH) { Mini.expand(nav, mem); return }
        val t = Tab.entries[e]
        if (t == Tab.SETTINGS) { open = false; panel = true; return }
        if (t == tab) { closeMenu(); return }
        back = null; open = false
        tab = t; shown = t
        seek++
    }

    LaunchedEffect(seek) {
        if (seek == 0) return@LaunchedEffect
        // Dos fotogramas: que ya esté la sección nueva y no la que se va
        withFrameNanos { }; withFrameNanos { }
        var n = 0
        while (!contentFocus && !open) {
            // Si el foco lo tiene un aviso o un diálogo, no se le quita
            if (!panel && (menuFocus || !mem.any)) runCatching { contentFr.requestFocus() }
            if (contentFocus) break
            delay(if (n++ < 60) 50 else 300)
        }
        if (!open) menuOn = false
    }
    // Con el panel abierto, el menú recogido no puede quedarse con el foco
    LaunchedEffect(panel, menuFocus) { if (panel && !menuFocus) menuOn = false }
    LaunchedEffect(contentFocus) { if (contentFocus && !open) menuOn = false }
    // Al entrar o al volver de una ficha; y si alguna vez nada tiene el foco, se recupera solo
    LaunchedEffect(Unit) {
        delay(if (mem.restore) 700 else 60)
        if (!contentFocus && !menuFocus) seek++
        var lost = 0
        while (true) {
            delay(500)
            lost = if (mem.any || panel || ProfileGate.open.value) 0 else lost + 1
            if (lost >= 2) { lost = 0; open = false; seek++ }
        }
    }

    var exitArmed by remember { mutableStateOf(false) }
    LaunchedEffect(exitArmed) { if (exitArmed) { delay(2500); exitArmed = false } }
    androidx.activity.compose.BackHandler(enabled = !exitArmed && !ProfileGate.open.value) {
        when {
            !open -> openMenu(toTop = true)
            tab != Tab.HOME -> { tab = Tab.HOME; shown = Tab.HOME; back = null; focusMenu(Tab.HOME.ordinal) }
            else -> {
                exitArmed = true
                android.widget.Toast.makeText(ctx, "Pulsa Atrás otra vez para salir", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    val p by animateFloatAsState(if (open) 1f else 0f, tween(if (level == 0) 0 else 220, easing = FastOutSlowInEasing), label = "menu")
    val base = LocalDims.current
    val dims = remember(base) { base.copy(edge = 26.dp) }

    Box(Modifier.fillMaxSize()) {
        // Vídeo que sigue de fondo, detrás de todo
        if (Mini.place(nav) == Mini.BACK) Mini.session.value?.let { MiniBackdrop(it) }
        // Entrada de cada sección: aparece desde el negro (la anterior se quita del todo antes)
        key(shown) {
            val a = remember { Animatable(if (level == 0) 1f else 0f) }
            LaunchedEffect(Unit) { a.animateTo(1f, tween(240)) }
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = a.value }) {
                Box(
                    Modifier.fillMaxSize().padding(start = RAIL)
                        .onFocusChanged { contentFocus = it.hasFocus }
                        .onKeyEvent { ev ->
                            if (ev.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_DPAD_LEFT || ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                            val seq = mem.seq
                            val moved = fm.moveFocus(FocusDirection.Left)
                            // Con el botón mantenido se para en lo primero: para abrir el menú hay que volver a pulsar
                            if (!moved && mem.seq == seq && ev.nativeKeyEvent.repeatCount == 0) openMenu(toTop = false)
                            true
                        }
                        .focusRequester(contentFr).focusGroup(),
                ) {
                    CompositionLocalProvider(LocalDims provides dims, LocalRail provides RAIL) {
                        Box(Modifier.fillMaxSize().padding(top = if (shown == Tab.HOME || shown == Tab.MOVIES || shown == Tab.SERIES) 0.dp else 24.dp)) { content(shown) }
                    }
                }
            }
        }

        // Recogido, cada opción ocupa solo su icono: así no queda nada invisible tapando el contenido
        val unfolded by remember { derivedStateOf { p > 0.001f } }
        // Sombra del menú abierto, por encima del contenido
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = p }.background(
            Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.98f), 0.20f to Color.Black.copy(alpha = 0.96f), 0.42f to Color.Black.copy(alpha = 0.72f), 0.70f to Color.Black.copy(alpha = 0.30f), 1f to Color.Black.copy(alpha = 0.15f))))

        Column(
            Modifier.fillMaxHeight().padding(start = 10.dp, top = 22.dp, bottom = 26.dp)
                .focusProperties { canFocus = menuOn }
                .onFocusChanged { menuFocus = it.hasFocus }
                .onPreviewKeyEvent { ev ->
                    val code = ev.nativeKeyEvent.keyCode
                    val dir = when (code) {
                        android.view.KeyEvent.KEYCODE_DPAD_UP -> -1
                        android.view.KeyEvent.KEYCODE_DPAD_DOWN -> 1
                        android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> 0
                        else -> return@onPreviewKeyEvent false
                    }
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                    // Aún esperando a que cargue la sección: la primera pulsación vuelve a enseñar el menú
                    if (!open) { if (code != android.view.KeyEvent.KEYCODE_DPAD_RIGHT) open = true; return@onPreviewKeyEvent true }
                    if (code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) { closeMenu(); return@onPreviewKeyEvent true }
                    if (dir != 0) {
                        val i = entries.indexOf(TvMenu.focused)
                        entries.getOrNull(if (i < 0) 0 else i + dir)?.let { runCatching { fr(it).requestFocus() } }
                    }
                    true
                },
        ) {
            Box(Modifier.height(46.dp).padding(start = 12.dp).graphicsLayer { alpha = p; translationX = (1f - p) * -14.dp.toPx() }) {
                Column { Logo(17); Greeting() }
            }
            entries.forEach { e ->
                if (e == Tab.SETTINGS.ordinal) Spacer(Modifier.weight(1f))
                val t = if (e < 0) null else Tab.entries[e]
                MenuItem(
                    label = t?.label ?: if (e == WATCH) "Volver al vídeo" else prefs.profile.name, icon = if (e == WATCH) SetIcons.Expand else iconOf(t), selected = t == tab,
                    requester = fr(e), wide = menuOn || unfolded, p = { p }, onFocus = { TvMenu.focused = e }, onClick = { if (open) select(e) else open = true },
                )
                // Lo tuyo, separado de las secciones
                if (e == Tab.MYLIST.ordinal) Spacer(Modifier.height(14.dp))
            }
        }
    }
    // El panel se dibuja por encima del vídeo en pequeño (lo pone App)
    DisposableEffect(panel) {
        TvOverlay.content.value = if (panel) ({ QuickPanel(onClose = { closePanel() }, onPage = { closePanel(it) }) }) else null
        onDispose { TvOverlay.content.value = null }
    }
}

/** Lo que va por encima de todo, incluido el vídeo en pequeño. */
internal object TvOverlay { val content = mutableStateOf<(@Composable () -> Unit)?>(null) }

private object TvMenu { var focused = Tab.HOME.ordinal }

@Composable
private fun MenuItem(label: String, icon: ImageVector, selected: Boolean, requester: FocusRequester, wide: Boolean, p: () -> Float, onFocus: () -> Unit, onClick: () -> Unit) {
    Focusable(Modifier.width(if (wide) ITEM_W else 49.dp).height(41.dp), key = "nav:$label", focusRequester = requester, shape = RoundedCornerShape(12.dp),
        focusScale = 1f, onFocus = onFocus, onClick = onClick) { focused ->
        Row(Modifier.fillMaxSize().background(if (focused) Color.White else Color.Transparent), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(46.dp), contentAlignment = Alignment.Center) {
                Icon(icon, label, tint = if (focused) Color.Black else if (selected) Color.White else Col.Sub, modifier = Modifier.size(23.dp))
            }
            // Barrita de la sección en la que estás
            if (selected) Box(Modifier.graphicsLayer { alpha = if (focused) 0f else 1f }.width(3.dp).height(18.dp).clip(RoundedCornerShape(50)).background(Color.White))
            else Spacer(Modifier.width(3.dp))
            if (wide) Text(label, color = if (focused) Color.Black else if (selected) Color.White else Col.Text.copy(alpha = 0.82f), fontSize = 16.sp, maxLines = 1,
                fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium,
                modifier = Modifier.padding(start = 10.dp).graphicsLayer { alpha = p(); translationX = (1f - p()) * -14.dp.toPx() })
        }
    }
}

// ───────────── Iconos del menú (de línea, todos con el mismo grosor) ─────────────

private fun line(name: String, block: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.White), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block)
    }.build()
private fun PathBuilder.circle(x: Float, y: Float, r: Float) {
    moveTo(x - r, y); arcToRelative(r, r, 0f, true, true, 2 * r, 0f); arcToRelative(r, r, 0f, true, true, -2 * r, 0f); close()
}
private fun PathBuilder.box(l: Float, t: Float, r: Float, b: Float) { moveTo(l, t); lineTo(r, t); lineTo(r, b); lineTo(l, b); close() }
private fun PathBuilder.seg(x: Float, y: Float, x2: Float, y2: Float) { moveTo(x, y); lineTo(x2, y2) }

private val icons: Map<Tab?, ImageVector> by lazy {
    mapOf(
        null to line("perfil") { circle(12f, 8f, 3.8f); moveTo(4.5f, 20f); curveTo(4.8f, 15.8f, 8f, 14.2f, 12f, 14.2f); curveTo(16f, 14.2f, 19.2f, 15.8f, 19.5f, 20f) },
        Tab.HOME to line("inicio") { moveTo(4f, 11f); lineTo(12f, 4f); lineTo(20f, 11f); lineTo(20f, 20f); lineTo(14.5f, 20f); lineTo(14.5f, 14.5f); lineTo(9.5f, 14.5f); lineTo(9.5f, 20f); lineTo(4f, 20f); close() },
        Tab.SEARCH to line("buscar") { circle(11f, 11f, 6.5f); seg(16f, 16f, 20.5f, 20.5f) },
        Tab.MYLIST to line("mio") { moveTo(6f, 4f); lineTo(18f, 4f); lineTo(18f, 20.5f); lineTo(12f, 16f); lineTo(6f, 20.5f); close() },
        Tab.SERIES to line("series") { box(3f, 5f, 21f, 17f); seg(8f, 20.5f, 16f, 20.5f) },
        Tab.MOVIES to line("peliculas") { box(3.5f, 4.5f, 20.5f, 19.5f); seg(8f, 4.5f, 8f, 19.5f); seg(16f, 4.5f, 16f, 19.5f); seg(3.5f, 12f, 20.5f, 12f) },
        Tab.LIVE to line("directo") { circle(12f, 12f, 8.7f); moveTo(10.2f, 8.6f); lineTo(15.4f, 12f); lineTo(10.2f, 15.4f); close() },
        Tab.GUIDE to line("guia") { circle(12f, 12f, 8.7f); moveTo(12f, 7.2f); lineTo(12f, 12.2f); lineTo(15.4f, 14.2f) },
        Tab.UPCOMING to line("proximos") { box(4f, 6f, 20f, 20f); seg(4f, 10.6f, 20f, 10.6f); seg(8.5f, 3.4f, 8.5f, 7f); seg(15.5f, 3.4f, 15.5f, 7f) },
        Tab.MYCONTENT to line("contenido") { moveTo(3.5f, 6f); lineTo(9.6f, 6f); lineTo(11.6f, 8.2f); lineTo(20.5f, 8.2f); lineTo(20.5f, 19f); lineTo(3.5f, 19f); close() },
        Tab.SETTINGS to line("ajustes") { seg(4f, 8f, 13f, 8f); circle(15.2f, 8f, 2.2f); seg(17.4f, 8f, 20f, 8f); seg(4f, 16f, 6.6f, 16f); circle(8.8f, 16f, 2.2f); seg(11f, 16f, 20f, 16f) },
    )
}
internal fun menuIcon(t: Tab): ImageVector = iconOf(t)
private fun iconOf(t: Tab?): ImageVector = icons[t] ?: icons.getValue(Tab.HOME)
