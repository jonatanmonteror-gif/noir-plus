package com.noirplus.tv.ui

import android.content.Context
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.tv.BuildConfig
import com.noirplus.tv.data.Kind
import com.noirplus.tv.data.Repo
import com.noirplus.tv.data.Sync
import com.noirplus.tv.data.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Lo que hacen los ajustes rápidos (listas, actualización, servidor). Vive fuera de las pantallas:
 * si cierras el panel a medias, la descarga sigue y al volver a abrirlo ves cómo va.
 */
object Quick {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val refreshing = mutableStateOf(false)
    val refreshStatus = mutableStateOf<String?>(null)
    val updStatus = mutableStateOf<String?>(null)
    val updRelease = mutableStateOf<Updater.Release?>(null)
    val updProgress = mutableStateOf<Float?>(null)
    val server = mutableStateOf<String?>(null)
    /** Lo último que se ha pulsado: su resultado es el que se enseña en el panel. */
    val last = mutableStateOf("")

    /** Al abrir el panel o los ajustes no se enseñan resultados de otro día. */
    fun clearOld() {
        if (!refreshing.value) refreshStatus.value = null
        if (updProgress.value == null && updRelease.value == null) updStatus.value = null
        if (server.value != "Probando…") server.value = null
    }

    fun refresh(kinds: List<Kind>?) {
        if (refreshing.value) return
        last.value = "list"
        if (Repo.autoBusyState.value) { refreshStatus.value = "Ya se está actualizando sola. Tarda unos segundos."; return }
        refreshing.value = true
        scope.launch {
            try {
                val nf = java.text.NumberFormat.getIntegerInstance(java.util.Locale("es", "ES"))
                val done = mutableListOf<String>()
                val news = mutableListOf<String>()
                var failed: String? = null
                var counted = false
                Repo.refresh(kinds) { st ->
                    if (st.count != null && st.new != null) { counted = true; if (st.new > 0) news += "${nf.format(st.new)} ${kindPlural(st.kind)}" }
                    if (st.error != null) failed = "Error en ${kindPlural(st.kind)}: ${st.error}"
                    refreshStatus.value = when {
                        st.error != null -> failed
                        st.count == null -> (done + "actualizando ${kindPlural(st.kind)}…").joinToString("  ·  ")
                        else -> { done += "${kindPlural(st.kind)} ✓"; done.joinToString("  ·  ") }
                    }
                }
                refreshStatus.value = if (done.isEmpty()) failed ?: "No se ha podido actualizar la lista." else
                    "Listo: " + done.joinToString("  ·  ") + (failed?.let { "\n$it" } ?: "") +
                        if (news.isNotEmpty()) "\nNuevo desde la última vez: " + news.joinToString(", ") else if (counted) "\nNada nuevo desde la última vez." else ""
            } catch (c: kotlinx.coroutines.CancellationException) { throw c
            } catch (t: Throwable) { refreshStatus.value = "No se ha podido actualizar la lista."
            } finally { refreshing.value = false }
        }
    }

    /** Busca una versión nueva; con [install], además la descarga y abre el instalador. */
    fun checkUpdates(ctx: Context, install: Boolean = false) {
        if (updStatus.value == "Buscando…" || updProgress.value != null) return
        last.value = "app"
        updStatus.value = "Buscando…"
        scope.launch {
            val r = runCatching { Updater.latest() }.getOrNull()
            when {
                r == null -> updStatus.value = "No se pudo comprobar. Revisa la conexión."
                r.versionCode <= Updater.currentCode -> updStatus.value = "Tienes la última versión."
                else -> {
                    updRelease.value = r
                    updStatus.value = "Disponible: ${r.name}"
                    if (install) installUpdate(ctx, r)
                }
            }
        }
    }

    fun installUpdate(ctx: Context, rel: Updater.Release) {
        if (updProgress.value != null) return
        last.value = "app"
        updProgress.value = 0f
        updStatus.value = "Descargando…"
        scope.launch {
            try {
                val f = Updater.download(ctx, rel) { p -> updProgress.value = p }
                updStatus.value = "Verificado. Abriendo el instalador…"
                if (!Updater.install(ctx, f)) updStatus.value = "Permite «Instalar apps desconocidas» para Noir+ y vuelve a pulsar."
            } catch (t: Throwable) {
                updStatus.value = t.message ?: "Error al descargar"
            } finally {
                updProgress.value = null
            }
        }
    }

    fun updateApp(ctx: Context) { updRelease.value?.let { installUpdate(ctx, it) } ?: checkUpdates(ctx, install = true) }

    fun checkServer() {
        if (server.value == "Probando…") return
        server.value = "Probando…"
        scope.launch {
            val changed = runCatching { Repo.checkServer(force = true) }.getOrDefault(false)
            server.value = if (changed) "Cambiado a otro" else "Comprobado"
            Repo.serverNotice.value = null
        }
    }

    fun ago(): String {
        val at = Repo.prefs.lastListRefresh.takeIf { it > 0 } ?: Repo.loadedAt
        val mins = (System.currentTimeMillis() - at) / 60_000
        return when {
            mins < 1 -> "Ahora mismo"
            mins < 60 -> "Hace $mins min"
            mins < 60 * 24 -> "Hace ${mins / 60} h"
            mins < 60 * 48 -> "Ayer"
            else -> "Hace ${mins / 1440} días"
        }
    }

    @Composable
    fun listText(): String {
        Repo.dataVersion.intValue // se vuelve a leer al terminar
        return if (refreshing.value || Repo.autoBusyState.value) "Actualizando…" else ago()
    }

    @Composable
    fun appText(): String = when {
        updProgress.value != null -> "Descargando ${((updProgress.value ?: 0f) * 100).toInt()} %"
        updStatus.value == "Buscando…" -> "Buscando…"
        updRelease.value != null -> "Hay una nueva"
        else -> BuildConfig.VERSION_NAME
    }
}

/** En qué apartado de los ajustes completos se entra desde el panel. */
object TvSettingsNav {
    val page = mutableStateOf("Rápidos")
    /** Sube cada vez que se entra desde el panel: el foco va al icono de ese apartado. */
    val entry = mutableIntStateOf(0)
}

fun onOff(on: Boolean) = if (on) "Activado" else "Desactivado"

// ───────────── Panel de ajustes rápidos ─────────────

/** Panel a la derecha, encima de lo que haya. Todo se queda dentro hasta que pulsas Atrás. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun QuickPanel(onClose: () -> Unit, onPage: (String) -> Unit) {
    val prefs = Repo.prefs
    val ctx = LocalContext.current
    prefs.changes.intValue
    val level = animLevel()
    val first = remember { FocusRequester() }
    var has by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(level == 0) }
    val p by animateFloatAsState(if (shown) 1f else 0f, tween(if (level == 0) 0 else 240, easing = FastOutSlowInEasing), label = "panel")
    LaunchedEffect(Unit) {
        Quick.clearOld()
        shown = true
        for (n in 0 until 40) { if (has) break; runCatching { first.requestFocus() }; delay(30) }
    }
    androidx.activity.compose.BackHandler { onClose() }
    val clock by produceState("") {
        val f = java.text.SimpleDateFormat("HH:mm", java.util.Locale("es", "ES"))
        while (true) { value = f.format(java.util.Date()); delay(5000) }
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = p }.background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.25f), 0.6f to Color.Black.copy(alpha = 0.6f), 1f to Color.Black.copy(alpha = 0.85f))))
        Column(
            Modifier.align(Alignment.CenterEnd).padding(22.dp).width(396.dp).fillMaxHeight()
                .graphicsLayer { alpha = p; translationX = (1f - p) * 60.dp.toPx() }
                .clip(RoundedCornerShape(22.dp)).background(Color(0xFF151518))
                .onFocusChanged { has = it.hasFocus }
                .focusProperties { exit = { FocusRequester.Cancel } }.focusGroup()
                .padding(horizontal = 18.dp, vertical = 18.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Ajustes rápidos", color = Col.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(prefs.profile.name, color = Col.Sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(clock, color = Col.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(16.dp))
            val tiles = buildList<@Composable (Modifier) -> Unit> {
                add { m -> Tile(m.focusRequester(first), SetIcons.List, "Actualizar lista", Quick.listText()) { Quick.refresh(null) } }
                add { m -> Tile(m, SetIcons.App, "Actualizar app", Quick.appText()) { Quick.updateApp(ctx) } }
                if (prefs.type == "xtream") add { m -> Tile(m, SetIcons.Server, "Servidor", Quick.server.value ?: "Comprobar") { Quick.checkServer() } }
                add { m -> Tile(m, SetIcons.Next, "Siguiente capítulo", onOff(prefs.autoNext)) { prefs.autoNext = !prefs.autoNext } }
                add { m -> Tile(m, SetIcons.Screen, "Igualar pantalla", onOff(prefs.matchFps)) { prefs.matchFps = !prefs.matchFps } }
                if (prefs.profiles().size > 1) add { m -> Tile(m, SetIcons.People, "Perfil", prefs.profile.name) { ProfileGate.open.value = true; onClose() } }
                else if (Sync.enabled && !prefs.isKids) add { m -> Tile(m, SetIcons.Sync, "Sincronizar", Sync.status.value?.takeIf { it.isNotBlank() } ?: "Tus aparatos") { Sync.request(0) } }
            }
            tiles.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { it(Modifier.weight(1f)) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            // Resultado de lo último que has pulsado. El hueco está siempre, para que nada se mueva.
            Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
                Text((if (Quick.last.value == "app") Quick.updStatus.value else Quick.refreshStatus.value) ?: "La lista se actualiza sola cada vez que abres Noir+.",
                    color = Col.Sub, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.weight(1f))
            PanelLink(SetIcons.Play, "Reproducción") { onPage("Reproducción") }
            PanelLink(SetIcons.Subs, "Subtítulos", "Tamaño ${prefs.subSizeSp}") { onPage("Subtítulos") }
            if (!prefs.isKids) PanelLink(SetIcons.Folder, "Contenido y PIN") { onPage("Contenido") }
            PanelLink(SetIcons.Gear, "Todos los ajustes") { onPage("Rápidos") }
        }
    }
}

@Composable
private fun Tile(modifier: Modifier, icon: ImageVector, title: String, value: String, onClick: () -> Unit) {
    Focusable(modifier.height(86.dp), shape = RoundedCornerShape(14.dp), focusScale = 1f, onClick = onClick) { f ->
        Column(Modifier.fillMaxSize().background(if (f) Color.White else Color(0xFF26262B)).padding(horizontal = 14.dp, vertical = 10.dp)) {
            Icon(icon, null, tint = if (f) Color.Black else Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.weight(1f))
            Text(title, color = if (f) Color.Black else Col.Text, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, color = if (f) Color.Black.copy(alpha = 0.62f) else Color(0xFFA0A0A8), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PanelLink(icon: ImageVector, title: String, value: String = "", onClick: () -> Unit) {
    Focusable(Modifier.fillMaxWidth().height(42.dp), shape = RoundedCornerShape(11.dp), focusScale = 1f, onClick = onClick) { f ->
        Row(Modifier.fillMaxSize().background(if (f) Color.White else Color.Transparent).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = if (f) Color.Black else Color.White, modifier = Modifier.size(19.dp))
            Text(title, color = if (f) Color.Black else Col.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 13.dp))
            if (value.isNotEmpty()) Text(value, color = if (f) Color.Black.copy(alpha = 0.6f) else Color(0xFFA0A0A8), fontSize = 13.sp, maxLines = 1)
            Text("  ›", color = if (f) Color.Black else Col.Sub, fontSize = 16.sp)
        }
    }
}

// ───────────── Todos los ajustes ─────────────

internal class SettingsPage(val name: String, val icon: ImageVector, val sections: List<@Composable () -> Unit>)

/** Ajustes completos: tira de iconos arriba y, debajo, las filas del apartado elegido. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvSettingsPages(pages: List<SettingsPage>) {
    val d = LocalDims.current
    var name by TvSettingsNav.page
    val cur = pages.firstOrNull { it.name == name } ?: pages[0]
    val selFr = remember { FocusRequester() }
    val mem = LocalFocusMemory.current
    var strip by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }  // hasta que el foco está en su icono, moverse no cambia de apartado
    LaunchedEffect(TvSettingsNav.entry.intValue) {
        ready = false
        if (!mem.restore) for (n in 0 until 30) {
            delay(30)
            if (runCatching { selFr.requestFocus() }.isSuccess && strip) break
        }
        ready = true
    }
    // Atrás desde una opción sube a los iconos; desde los iconos, abre el menú
    androidx.activity.compose.BackHandler(enabled = rows) { runCatching { selFr.requestFocus() } }
    Column(Modifier.fillMaxSize().padding(start = d.edge, end = d.edge)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.Bottom) {
            Text("Ajustes", color = Col.Text, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("Noir+  ·  ${BuildConfig.VERSION_NAME}", color = Col.Sub, fontSize = 13.sp, modifier = Modifier.padding(bottom = 5.dp))
        }
        Row(
            Modifier.fillMaxWidth().onFocusChanged { strip = it.hasFocus }.focusProperties { enter = { selFr } }.focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            pages.forEach { pg ->
                val sel = pg === cur
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    var foc by remember { mutableStateOf(false) }
                    Focusable(
                        Modifier.fillMaxWidth().height(68.dp).onFocusChanged { foc = it.hasFocus }, key = "page:${pg.name}", shape = RoundedCornerShape(14.dp), focusScale = 1f,
                        focusRequester = if (sel) selFr else null,
                        onFocus = { if (ready && com.noirplus.tv.KeyClock.arrowRecently()) name = pg.name },
                        onClick = { name = pg.name },
                    ) { f ->
                        Box(Modifier.fillMaxSize().background(if (f) Color.White else if (sel) Color.White.copy(alpha = 0.26f) else Color(0xFF1D1D21)), contentAlignment = Alignment.Center) {
                            Icon(pg.icon, pg.name, tint = if (f) Color.Black else if (sel) Color.White else Color(0xFFB9B9C0), modifier = Modifier.size(27.dp))
                        }
                    }
                    Text(pg.name, color = if (sel || foc) Color.White else Color(0xFFA0A0A8), fontSize = 14.sp, maxLines = 1, textAlign = TextAlign.Center,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        key(cur.name) {
            Column(Modifier.fillMaxWidth().weight(1f).onFocusChanged { rows = it.hasFocus }.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
                cur.sections.forEach { it() }
            }
        }
    }
}

/** Fila de los ajustes completos: título y explicación a la izquierda, y a la derecha lo que hay puesto. */
@Composable
internal fun TvRow(label: String, value: String? = null, note: String? = null, key: String, danger: Boolean = false, chevron: Boolean = false, onClick: () -> Unit) {
    Focusable(Modifier.fillMaxWidth(), key = key, shape = RoundedCornerShape(12.dp), focusScale = 1f, onClick = onClick) { f ->
        Row(Modifier.fillMaxWidth().background(if (f) Color.White else Color.Transparent).heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 18.dp)) {
                Text(label, color = if (f) Color.Black else if (danger) Col.Error else Col.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                note?.let { Text(it, color = if (f) Color.Black.copy(alpha = 0.62f) else Color(0xFFA0A0A8), fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp)) }
            }
            if (!value.isNullOrBlank()) Text(value, color = if (f) Color.Black else if (value == "Desactivado") Col.Sub else Col.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 380.dp))
            if (chevron) Text("   ›", color = if (f) Color.Black else Col.Sub, fontSize = 17.sp)
        }
    }
}

@Composable
internal fun TvDivider() = Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(Color.White.copy(alpha = 0.10f)))

// ───────────── Iconos (Lucide, licencia ISC: https://lucide.dev/license) ─────────────

private fun lucide(name: String, d: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(addPathNodes(d), stroke = SolidColor(Color.White), strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()

internal object SetIcons {
    val Pause by lazy { lucide("pause", "M15 3h3a1 1 0 0 1 1 1v16a1 1 0 0 1 -1 1h-3a1 1 0 0 1 -1 -1v-16a1 1 0 0 1 1 -1Z M6 3h3a1 1 0 0 1 1 1v16a1 1 0 0 1 -1 1h-3a1 1 0 0 1 -1 -1v-16a1 1 0 0 1 1 -1Z") }
    val Expand by lazy { lucide("maximize", "M8 3H5a2 2 0 0 0-2 2v3 M21 8V5a2 2 0 0 0-2-2h-3 M3 16v3a2 2 0 0 0 2 2h3 M16 21h3a2 2 0 0 0 2-2v-3") }
    val Close by lazy { lucide("x", "M18 6 6 18 M6 6l12 12") }
    val List by lazy { lucide("refresh-cw", "M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8 M21 3v5h-5 M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16 M8 16H3v5") }
    val App by lazy { lucide("download", "M12 15V3 M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4 M7 10l5 5 5-5") }
    val Server by lazy { lucide("server", "M4 2h16a2 2 0 0 1 2 2v4a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-4a2 2 0 0 1 2 -2Z M4 14h16a2 2 0 0 1 2 2v4a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-4a2 2 0 0 1 2 -2Z M6 6L6.01 6 M6 18L6.01 18") }
    val Next by lazy { lucide("skip-forward", "M21 4v16 M6.029 4.285A2 2 0 0 0 3 6v12a2 2 0 0 0 3.029 1.715l9.997-5.998a2 2 0 0 0 .003-3.432z") }
    val Screen by lazy { lucide("monitor", "M4 3h16a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2Z M8 21L16 21 M12 17L12 21") }
    val People by lazy { lucide("users", "M14 22v-1a3 3 0 0 0-3-3H5a3 3 0 0 0-3 3v1 M22 16v-1a3 3 0 0 0-3-3h-4 M13 5a3 3 0 1 0 6 0a3 3 0 1 0 -6 0 M5 11a3 3 0 1 0 6 0a3 3 0 1 0 -6 0") }
    val Sync by lazy { lucide("repeat", "M17 2l4 4-4 4 M3 11v-1a4 4 0 0 1 4-4h14 m7 22-4-4 4-4 M21 13v1a4 4 0 0 1-4 4H3") }
    val Play by lazy { lucide("play", "M5 5a2 2 0 0 1 3.008-1.728l11.997 6.998a2 2 0 0 1 .003 3.458l-12 7A2 2 0 0 1 5 19z") }
    val Subs by lazy { lucide("captions", "M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2Z M7 15h4m4 0h2M7 11h2m4 0h4") }
    val Folder by lazy { lucide("folder-lock", "M15 17h6a1 1 0 0 1 1 1v3a1 1 0 0 1 -1 1h-6a1 1 0 0 1 -1 -1v-3a1 1 0 0 1 1 -1Z M10 20H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h3.9a2 2 0 0 1 1.69.9l.81 1.2a2 2 0 0 0 1.67.9H20a2 2 0 0 1 2 2v2.5 M20 17v-2a2 2 0 1 0-4 0v2") }
    val Gear by lazy { lucide("settings", "M9.671 4.136a2.34 2.34 0 0 1 4.659 0 2.34 2.34 0 0 0 3.319 1.915 2.34 2.34 0 0 1 2.33 4.033 2.34 2.34 0 0 0 0 3.831 2.34 2.34 0 0 1-2.33 4.033 2.34 2.34 0 0 0-3.319 1.915 2.34 2.34 0 0 1-4.659 0 2.34 2.34 0 0 0-3.32-1.915 2.34 2.34 0 0 1-2.33-4.033 2.34 2.34 0 0 0 0-3.831A2.34 2.34 0 0 1 6.35 6.051a2.34 2.34 0 0 0 3.319-1.915 M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0") }
    val Bolt by lazy { lucide("zap", "M15.914 4a1.5 1.5 0 0 0-2.474-1.561l-9 9A1.5 1.5 0 0 0 5.5 14h4.002a.5.5 0 0 1 .471.666L8.086 20a1.5 1.5 0 0 0 2.475 1.56l9-9A1.5 1.5 0 0 0 18.5 10h-3.997a.5.5 0 0 1-.472-.667z") }
    val User by lazy { lucide("circle-user", "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0 M9 10a3 3 0 1 0 6 0a3 3 0 1 0 -6 0 M7 20.662V19a2 2 0 0 1 2-2h6a2 2 0 0 1 2 2v1.662") }
    val Key by lazy { lucide("key-round", "M2.586 17.414A2 2 0 0 0 2 18.828V21a1 1 0 0 0 1 1h3a1 1 0 0 0 1-1v-1a1 1 0 0 1 1-1h1a1 1 0 0 0 1-1v-1a1 1 0 0 1 1-1h.172a2 2 0 0 0 1.414-.586l.814-.814a6.5 6.5 0 1 0-4-4z M16 7.5a0.5 0.5 0 1 0 1 0a0.5 0.5 0 1 0 -1 0") }
    val Image by lazy { lucide("image", "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2Z M7 9a2 2 0 1 0 4 0a2 2 0 1 0 -4 0 M21 15l-3.086-3.086a2 2 0 0 0-2.828 0L6 21") }
    val Devices by lazy { lucide("monitor-smartphone", "M10 14v4 M18 5a2 2 0 0 0-2-2H4a2 2 0 0 0-2 2v7a2 2 0 0 0 2 2h7 M7 18h4 M17 9h3a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-3a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2Z") }
    val Info by lazy { lucide("info", "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0 M12 16v-4 M12 8h.01") }
}
