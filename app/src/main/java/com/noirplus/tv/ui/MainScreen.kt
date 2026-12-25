package com.noirplus.tv.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.tv.data.Category
import com.noirplus.tv.data.Library
import com.noirplus.tv.data.Platforms
import com.noirplus.tv.data.Tmdb
import com.noirplus.tv.data.Item
import com.noirplus.tv.data.Kind
import com.noirplus.tv.data.PlayRequest
import com.noirplus.tv.data.Repo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Tab(val label: String) {
    HOME("Inicio"), MYLIST("Mi Noir+"), SEARCH("Buscar"), LIVE("Directo"), GUIDE("Programación"), MOVIES("Películas"), SERIES("Series"), UPCOMING("Próximos"),
    RATINGS("Valoraciones"), SETTINGS("Ajustes"), MYCONTENT("Mi contenido")
}

@Composable
fun MainScreen() {
    val d = LocalDims.current
    when {
        d.compact -> PhoneMain()
        // Tele: menú lateral. Tableta (táctil): menú arriba.
        d.tv -> TvMain { TabContent(it) }
        else -> BigScreenMain()
    }
}

@Composable
private fun TabContent(t: Tab) {
    when (t) {
        Tab.HOME -> HomeContent()
        Tab.LIVE -> LiveContent()
        Tab.GUIDE -> GuideContent()
        Tab.MOVIES -> BrowseContent(Kind.MOVIE)
        Tab.SERIES -> BrowseContent(Kind.SERIES)
        Tab.UPCOMING -> UpcomingContent()
        Tab.MYLIST -> MyListContent()
        Tab.MYCONTENT -> MyContentContent()
        Tab.RATINGS -> RatingsContent()
        Tab.SEARCH -> SearchContent()
        Tab.SETTINGS -> SettingsContent()
    }
}

// ───────────────────────────── TV / tablet ─────────────────────────────

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun BigScreenMain() {
    val d = LocalDims.current
    // Se guarda fuera de la pantalla: al volver de una ficha sigues en la misma pestaña
    var tab by TvTabs.tab
    var shown by TvTabs.shown
    val requesters = remember { Tab.entries.associateWith { FocusRequester() } }
    val mem = LocalFocusMemory.current
    var hasFocus by remember { mutableStateOf(false) }

    // En TV, al pasar por las pestañas esperamos a que el usuario se quede quieto antes de cargar.
    LaunchedEffect(tab) {
        if (d.tv) delay(180)
        shown = tab
    }
    // Si se desactiva «Programación» estando en esa pestaña, se vuelve a Inicio.
    LaunchedEffect(Repo.prefs.changes.intValue) {
        if (tab == Tab.GUIDE && !Repo.prefs.guideEnabled) tab = Tab.HOME
    }
    LaunchedEffect(Unit) {
        if (!d.tv) return@LaunchedEffect
        delay(if (mem.restore) 700 else 120)
        if (!hasFocus) runCatching { requesters.getValue(tab).requestFocus() }
    }

    // Atrás en la tele: del contenido al menú de arriba, del menú a Inicio, y en Inicio pide confirmar para salir
    var menuFocus by remember { mutableStateOf(false) }
    var exitArmed by remember { mutableStateOf(false) }
    val backCtx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(exitArmed) { if (exitArmed) { delay(2500); exitArmed = false } }
    androidx.activity.compose.BackHandler(enabled = d.tv && !exitArmed && !ProfileGate.open.value) {
        when {
            // Al subir al menú, la lista vuelve al principio: al bajar otra vez se empieza por arriba
            !menuFocus -> { runCatching { requesters.getValue(tab).requestFocus() }; TvTabs.toTop.intValue++ }
            tab != Tab.HOME -> { tab = Tab.HOME; runCatching { requesters.getValue(Tab.HOME).requestFocus() } }
            else -> {
                exitArmed = true
                android.widget.Toast.makeText(backCtx, "Pulsa Atrás otra vez para salir", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(Modifier.fillMaxSize().onFocusChanged { hasFocus = it.hasFocus }) {
        Row(
            Modifier.fillMaxWidth().onFocusChanged { menuFocus = it.hasFocus }
                .padding(start = d.edge, end = d.edge, top = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Logo(22)
                Greeting(Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.width(18.dp))
            // Al cambiar de pestaña con el mando: solo cambia si llegas con las flechas, no si el foco cae solo
            val onTab: (Tab) -> Unit = { t ->
                if (t == tab) Unit
                else if (com.noirplus.tv.KeyClock.arrowRecently()) tab = t
                else runCatching { requesters.getValue(tab).requestFocus() }
            }
            Row(
                Modifier.focusRestorer(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Orden de las pestañas de texto (Buscar y Ajustes van a la derecha del todo, como iconos)
                // «Programación» solo si está activada en Ajustes (de serie, desactivada).
                val guideOn = Repo.prefs.run { changes.intValue; guideEnabled }
                val myOn = Repo.prefs.run { changes.intValue; myContentOn && myContentUrl.isNotBlank() && profile.myContent }
                listOfNotNull(Tab.HOME, Tab.LIVE, Tab.MYLIST, Tab.SERIES, Tab.MOVIES, Tab.UPCOMING, Tab.MYCONTENT.takeIf { myOn }, Tab.GUIDE.takeIf { guideOn }).forEach { t ->
                    TabItem(t.label, selected = t == tab, requester = requesters.getValue(t), onClick = { tab = t }, onFocused = { onTab(t) })
                }
            }
            Spacer(Modifier.weight(1f))
            // A la derecha del todo: cambiar de perfil (si hay varios), la lupa (Buscar) y la rueda (Ajustes)
            val multiProfile = Repo.prefs.run { changes.intValue; profiles().size > 1 }
            val profileFr = remember { FocusRequester() }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (multiProfile) {
                    TabIcon(Icons.Filled.Person, "Cambiar de perfil", selected = false, requester = profileFr,
                        onClick = { ProfileGate.open.value = true }, onFocused = {})
                }
                TabIcon(Icons.Filled.Search, "Buscar", selected = tab == Tab.SEARCH, requester = requesters.getValue(Tab.SEARCH),
                    onClick = { tab = Tab.SEARCH }, onFocused = { onTab(Tab.SEARCH) })
                TabIcon(Icons.Filled.Settings, "Ajustes", selected = tab == Tab.SETTINGS, requester = requesters.getValue(Tab.SETTINGS),
                    onClick = { tab = Tab.SETTINGS }, onFocused = { onTab(Tab.SETTINGS) })
            }
        }
        Crossfade(targetState = shown, animationSpec = tween(if (d.tv) 0 else 220), modifier = Modifier.weight(1f).fillMaxWidth(), label = "tabs") { t ->
            TabContent(t)
        }
    }
}

@Composable
private fun TabItem(label: String, selected: Boolean, requester: FocusRequester, onClick: () -> Unit, onFocused: () -> Unit) {
    // Solo texto; debajo de la pestaña en la que estás, una franja
    Focusable(
        key = "tab:$label",
        focusRequester = requester,
        shape = RoundedCornerShape(8.dp),
        focusScale = 1f,
        onFocus = onFocused,
        onClick = onClick,
    ) { focused ->
        // Con el foco: pastilla blanca. En la que estás (sin foco): texto blanco con la franja debajo.
        Column(Modifier.background(if (focused) Color.White else Color.Transparent).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                label,
                color = when {
                    focused -> Color.Black
                    selected -> Col.Text
                    else -> Col.Sub
                },
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                fontSize = 16.sp,
            )
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier.width(if (selected) 22.dp else 0.dp).height(3.dp).clip(RoundedCornerShape(50))
                    .background(if (focused) Color.Black else Color.White.copy(alpha = 0.75f))
            )
        }
    }
}

/** Pestaña de la tele en forma de icono (lupa de Buscar, rueda de Ajustes), a la derecha del todo. */
@Composable
private fun TabIcon(icon: ImageVector, desc: String, selected: Boolean, requester: FocusRequester, onClick: () -> Unit, onFocused: () -> Unit) {
    Focusable(key = "tabi:$desc", focusRequester = requester, shape = RoundedCornerShape(8.dp), focusScale = 1f, onFocus = onFocused, onClick = onClick) { focused ->
        Column(Modifier.background(if (focused) Color.White else Color.Transparent).padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, desc, tint = if (focused) Color.Black else if (selected) Col.Text else Col.Sub, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(6.dp))
            Box(Modifier.width(if (selected) 22.dp else 0.dp).height(3.dp).clip(RoundedCornerShape(50))
                .background(if (focused) Color.Black else Color.White.copy(alpha = 0.75f)))
        }
    }
}

/** Pestaña de la tele, guardada fuera de la pantalla principal. */
internal object TvTabs {
    val tab = androidx.compose.runtime.mutableStateOf(Tab.HOME)
    val shown = androidx.compose.runtime.mutableStateOf(Tab.HOME)
    /** Sube cada vez que hay que llevar la lista de la pestaña al principio. */
    val toTop = androidx.compose.runtime.mutableIntStateOf(0)
}

// ───────────────────────────── Móvil ─────────────────────────────

internal enum class Section(val label: String, val icon: ImageVector) {
    HOME("Inicio", Icons.Filled.Home),
    SEARCH("Buscar", Icons.Filled.Search),
    MYLIST("Mi Noir+", Icons.Filled.Favorite),
    RATINGS("Valoraciones", ReviewIcon),
    SETTINGS("Ajustes", Icons.Filled.Settings),
}

private enum class Filter(val label: String) { ALL("Todo"), SERIES("Series"), MOVIES("Películas"), LIVE("Directo"), GUIDE("Programación"), UPCOMING("Próximos"), MYCONTENT("Mi contenido") }

@Composable
private fun PhoneMain() {
    val d = LocalDims.current
    var section by PhoneTabs.section
    // Fuera de la pantalla: al volver de una ficha o del reproductor sigues en la misma pestaña (p. ej. Próximos)
    var filterName by PhoneTabs.filter
    val filter = runCatching { Filter.valueOf(filterName) }.getOrDefault(Filter.ALL)

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (section == Section.HOME) {
                Row(Modifier.fillMaxWidth().padding(start = d.edge, end = d.edge, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Logo(24)
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = d.edge, end = d.edge, top = 12.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    val guideOn = Repo.prefs.run { changes.intValue; guideEnabled }
                    val myOn = Repo.prefs.run { changes.intValue; myContentOn && myContentUrl.isNotBlank() && profile.myContent }
                    Filter.entries.filter { (it != Filter.GUIDE || guideOn) && (it != Filter.MYCONTENT || myOn) }.forEach { f -> FilterTab(f.label, selected = f == filter) { filterName = f.name } }
                }
            } else {
                Text(
                    section.label,
                    fontFamily = InterDisplay, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Col.Text, letterSpacing = (-0.8).sp,
                    modifier = Modifier.padding(start = d.edge, end = d.edge, top = 18.dp, bottom = 6.dp),
                )
            }
            Crossfade(
                targetState = if (section == Section.HOME) "h-" + filter.name else section.name,
                animationSpec = tween(220),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "phone",
            ) { k ->
                when (k) {
                    "h-ALL" -> HomeContent()
                    "h-SERIES" -> BrowseContent(Kind.SERIES)
                    "h-MOVIES" -> BrowseContent(Kind.MOVIE)
                    "h-LIVE" -> LiveContent()
                    "h-GUIDE" -> GuideContent()
                    "h-UPCOMING" -> UpcomingContent()
                    "h-MYCONTENT" -> MyContentContent()
                    "SEARCH" -> SearchContent()
                    "MYLIST" -> MyListContent()
                    "RATINGS" -> RatingsContent()
                    else -> SettingsContent()
                }
            }
        }
        BottomBar(section, Modifier.align(Alignment.BottomCenter)) { section = it }
    }
}

/** Sección elegida en la barra de abajo del móvil (compartida con las demás pantallas). */
internal object PhoneTabs {
    val section = mutableStateOf(Section.HOME)
    /** Pestaña de arriba (Todo, Series, Películas, Directo, Próximos): se guarda fuera para volver a la misma. */
    val filter = mutableStateOf("ALL")
}

/** Barra de abajo en las pantallas que se abren encima (ficha, «Ver todo», carpetas…): vuelve a Inicio, Buscar, etc. */
@Composable
fun PhoneBottomBar(modifier: Modifier = Modifier) {
    val nav = LocalNav.current
    BottomBar(PhoneTabs.section.value, modifier) { s ->
        PhoneTabs.section.value = s
        while (nav.top != Screen.Main && nav.pop()) Unit
    }
}

@Composable
private fun FilterTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val w by animateDpAsState(if (selected) 20.dp else 0.dp, tween(220), label = "underline")
    Column(
        Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, color = if (selected) Col.Text else Col.Sub, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        Spacer(Modifier.height(5.dp))
        Box(Modifier.width(w).height(3.dp).clip(RoundedCornerShape(50)).background(Col.Text))
    }
}

@Composable
private fun BottomBar(current: Section, modifier: Modifier, onSelect: (Section) -> Unit) {
    Row(
        modifier
            .padding(horizontal = 14.dp, vertical = 14.dp)
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(50))
            .background(Col.Surface.copy(alpha = 0.94f))
            .border(0.5.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(50)),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Section.entries.filter { it != Section.RATINGS || Repo.prefs.ratingsEnabled }.forEach { s ->
            val sel = s == current
            val dot by animateDpAsState(if (sel) 4.dp else 0.dp, tween(200), label = "dot")
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(s) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                val pop by androidx.compose.animation.core.animateFloatAsState(
                    if (sel) 1.12f else 1f,
                    androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 500f), label = "pop",
                )
                Icon(s.icon, s.label, tint = if (sel) Color.White else Col.Sub,
                    modifier = Modifier.size(25.dp).graphicsLayer { scaleX = pop; scaleY = pop })
                Box(Modifier.padding(top = 4.dp).size(dot).clip(RoundedCornerShape(50)).background(Color.White))
            }
        }
    }
}

/** «Mi Noir+»: lo tuyo en un solo sitio. Lo que tienes a medias, tu lista, tus avisos y lo que has visto. */
@Composable
fun MyListContent() {
    val d = LocalDims.current
    val prefs = Repo.prefs
    val src = Repo.source ?: return Message("No hay ninguna lista configurada")
    val nav = LocalNav.current
    val menu = LocalItemMenu.current
    val changes = prefs.changes.intValue
    val history = remember(changes) { prefs.history() }
    val favs = remember(changes) { prefs.favorites() }
    val programs = remember(changes) { com.noirplus.tv.data.ProgramReminders.all().filter { it.start > System.currentTimeMillis() - 15 * 60_000L } }
    val ups = remember(changes) { com.noirplus.tv.data.Upcoming.reminders().sortedBy { it.date } }
    val seenKeys = remember(changes) { prefs.watched() }
    val seen by produceState(emptyList<Item>(), seenKeys, Repo.dataVersion.intValue) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val want = seenKeys.toSet()
            if (want.isEmpty()) emptyList() else {
                val by = listOf(Kind.MOVIE, Kind.SERIES).flatMap { k -> runCatching { src.all(k) }.getOrDefault(emptyList()).filter { it.key in want && prefs.visible(k, it.categoryId) } }
                    .associateBy { it.key }
                seenKeys.mapNotNull { by[it] }.take(40)
            }
        }
    }
    if (history.isEmpty() && favs.isEmpty() && programs.isEmpty() && ups.isEmpty() && seenKeys.isEmpty())
        return Message("Aquí saldrá lo tuyo: lo que tengas a medias, tu lista, tus avisos y lo que hayas visto.\nPulsa «Mi lista» en una película o serie para empezar.")
    val groups = listOf(
        "Mi lista · Películas" to favs.filter { it.kind == Kind.MOVIE },
        "Mi lista · Series" to favs.filter { it.kind == Kind.SERIES },
        "Mi lista · Canales" to favs.filter { it.kind == Kind.LIVE },
    ).filter { it.second.isNotEmpty() }
    TvRowScroll {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = d.bottomPad)) {
            if (history.isNotEmpty()) item(key = "mn-h") { ContinueRow(history, "mn-h") {} }
            groups.forEach { (title, list) ->
                item(key = "g-$title") {
                    Column {
                        SectionTitle(title, year = list.size.toString())
                        PosterRow("fav-$title", list, {}) { item ->
                            if (item.kind == Kind.LIVE) {
                                nav.push(
                                    Screen.Player(
                                        PlayRequest(url = src.streamUrl(item), title = item.name, key = item.key, image = item.image, isLive = true,
                                            channels = list, channelIndex = list.indexOf(item).coerceAtLeast(0))
                                    )
                                )
                            } else {
                                nav.push(Screen.Detail(item))
                            }
                        }
                    }
                }
            }
            if (programs.isNotEmpty() || ups.isNotEmpty()) item(key = "mn-a") {
                Column {
                    SectionTitle("Mis avisos", year = (programs.size + ups.size).toString())
                    TvHorizontalScroll {
                        LazyRow(contentPadding = PaddingValues(horizontal = d.edge, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(d.gap)) {
                            items(programs, key = { "p:" + it.id }) { r ->
                                val open = {
                                    menu(MenuTarget(r.title, null, "Aviso · ${r.channel.name}", favItem = null, rate = null, actions = listOf(
                                        "Ver el canal" to {
                                            nav.push(Screen.Player(PlayRequest(url = src.streamUrl(r.channel), title = r.channel.name, key = r.channel.key,
                                                image = r.channel.image, isLive = true, channels = listOf(r.channel), channelIndex = 0)))
                                        },
                                        "Quitar aviso" to { com.noirplus.tv.data.ProgramReminders.remove(r) },
                                    )))
                                }
                                WideCard(programWhen(r.start) + " · " + r.title + "\n" + r.channel.name, r.channel.image, null, "mn-p/${r.id}", onLongClick = open, onClick = open)
                            }
                            items(ups, key = { "u:" + com.noirplus.tv.data.Upcoming.remindKey(it) }) { up ->
                                WideCard(up.name + "\n" + com.noirplus.tv.data.Upcoming.label(up) + dayText(up.date), up.backdrop ?: up.poster, null,
                                    "mn-u/${com.noirplus.tv.data.Upcoming.remindKey(up)}",
                                    onLongClick = {
                                        menu(MenuTarget(up.name, up.poster, "Aviso", favItem = null, rate = null, actions = listOf(
                                            "Quitar aviso" to { com.noirplus.tv.data.Upcoming.toggleReminder(up); Unit })))
                                    },
                                    onClick = { nav.push(Screen.UpInfo(up)) })
                            }
                        }
                    }
                }
            }
            if (seen.isNotEmpty()) item(key = "mn-v") {
                Column {
                    SectionTitle("Visto hace poco")
                    PosterRow("mn-v", seen, {}) { nav.push(Screen.Detail(it)) }
                }
            }
        }
    }
}

/** «Hoy 22:00», «Mañana 09:30» o «24/12 22:00». */
private fun programWhen(t: Long): String {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = t }
    val n = java.util.Calendar.getInstance()
    fun day(x: java.util.Calendar) = x.get(java.util.Calendar.YEAR) * 1000 + x.get(java.util.Calendar.DAY_OF_YEAR)
    val today = day(n); n.add(java.util.Calendar.DAY_OF_YEAR, 1)
    val word = when (day(c)) { today -> "Hoy"; day(n) -> "Mañana"; else -> "${c.get(java.util.Calendar.DAY_OF_MONTH)}/${c.get(java.util.Calendar.MONTH) + 1}" }
    return word + String.format(" %02d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
}
private fun dayText(d: Int) = if (d > 0) " · ${d % 100}/${d / 100 % 100}" else ""

// ───────────────────────────── Contenido común ─────────────────────────────

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HomeContent() {
    val src = Repo.source ?: return Message("No hay ninguna lista configurada")
    val d = LocalDims.current
    val prefs = Repo.prefs
    val nav = LocalNav.current
    val changes = prefs.changes.intValue
    val history = remember(changes) { prefs.history() }
    val favs = remember(changes) { prefs.favorites().filter { it.kind != Kind.LIVE } }
    var hero by remember { mutableStateOf<Item?>(null) }
    // Inicio al estilo de las plataformas (sin carpetas del proveedor): tendencias, lo recién llegado,
    // capítulos nuevos y lo de cada plataforma. Las filas vacías no se muestran.
    val L = com.noirplus.tv.data.Library
    val homeRows: List<Triple<Kind, Category, String>> = remember {
        listOf(
            Triple(Kind.MOVIE, Category(L.TREND, "Películas en tendencia"), "Película"),
            Triple(Kind.SERIES, Category(L.NEW + "0-14", "Series con capítulos nuevos"), "Serie"),
            Triple(Kind.MOVIE, Category(L.NEW + "0-14", "Películas recién llegadas"), "Película"),
            Triple(Kind.SERIES, Category(L.TREND, "Series en tendencia"), "Serie"),
            Triple(Kind.SERIES, Category(L.PLAT + "Netflix", "Series de Netflix"), "Serie"),
            Triple(Kind.MOVIE, Category(L.PLAT + "Netflix", "Películas de Netflix"), "Película"),
            Triple(Kind.SERIES, Category(L.PLAT + "Max", "Series de Max"), "Serie"),
            Triple(Kind.MOVIE, Category(L.PLAT + "Prime Video", "Películas de Prime Video"), "Película"),
            Triple(Kind.SERIES, Category(L.PLAT + "Prime Video", "Series de Prime Video"), "Serie"),
            Triple(Kind.MOVIE, Category(L.PLAT + "Disney+", "Películas de Disney+"), "Película"),
            Triple(Kind.SERIES, Category(L.PLAT + "Apple TV+", "Series de Apple TV+"), "Serie"),
            Triple(Kind.SERIES, Category(L.PLAT + "Movistar Plus+", "Series de Movistar Plus+"), "Serie"),
            Triple(Kind.MOVIE, Category(L.PLAT + "Movistar Plus+", "Películas de Movistar Plus+"), "Película"),
            Triple(Kind.MOVIE, Category(L.PLAT + "SkyShowtime", "Películas de SkyShowtime"), "Película"),
            Triple(Kind.MOVIE, Category(L.PLAT + "Filmin", "Películas de Filmin"), "Película"),
        )
    }
    val featured by produceMemo("home-featured", emptyList<Item>(), changes, Repo.dataVersion.intValue) {
        // La portada enseña lo que más se está viendo ahora (tiene buenas imágenes); si no se sabe, lo último añadido
        val top = kotlinx.coroutines.withTimeoutOrNull(5000) {
            runCatching {
                val m = L.items(Kind.MOVIE, L.TREND).take(5); val sr = L.items(Kind.SERIES, L.TREND).take(5)
                (0 until 5).flatMap { listOfNotNull(sr.getOrNull(it), m.getOrNull(it)) }
            }.getOrNull()
        }
        if (top != null && top.size >= 4) top.take(8) else {
            val m = recentOf(Kind.MOVIE, 6)
            val sr = recentOf(Kind.SERIES, 4)
            (m.zip(sr).flatMap { listOf(it.first, it.second) } + m.drop(sr.size) + sr.drop(m.size)).take(8)
        }
    }

    val rows: LazyListScope.() -> Unit = {
        if (history.isNotEmpty()) {
            item(key = "history") { ContinueRow(history, "home-h") { hero = it } }
        }
        // Mi contenido vive en su propia pestaña (no se repite aquí en Inicio).
        // Recomendados para ti: solo si hay de dónde sacar gusto (Mi lista, valoraciones, terminado o continuar viendo).
        // Las filas vacías no se muestran solas (CategoryRow las oculta), pero evitamos calcularlas sin señal.
        val hasTaste = favs.isNotEmpty() || history.isNotEmpty() || prefs.ratings().isNotEmpty() || prefs.watched().isNotEmpty()
        if (hasTaste) {
            item(key = "reco-m") { CategoryRow(Kind.MOVIE, Category(L.RECO, "Películas recomendadas para ti"), tag = "Película") { hero = it } }
            item(key = "reco-s") { CategoryRow(Kind.SERIES, Category(L.RECO, "Series recomendadas para ti"), tag = "Serie") { hero = it } }
        }
        // «Mi lista» no sale en Inicio: está en «Mi Noir+»
        itemsIndexed(homeRows, key = { i, r -> "h$i:${r.first}:${r.second.id}" }) { _, (kind, c, tag) ->
            CategoryRow(kind, c, tag = tag) { hero = it }
        }
    }
    when {
        d.tv -> {
            val f = rememberFeatured(featured, running = hero == null)
            CineScreen(f, hero, "Bienvenido", onTop = { hero = null }, actions = { HeroActions(it, onNext = if (hero == null) f.next else null) }, content = rows)
        }
        else -> HeroList({
            if (d.compact) FeaturedPager(featured)
            else HeroArea(hero ?: cycling(featured), "Bienvenido", "Películas, series y canales en directo de tu lista")
        }, rows)
    }
}

/** Lo último añadido de un tipo (para "Recién llegados"). */
suspend fun recentOf(kind: Kind, n: Int): List<Item> {
    val src = Repo.source ?: return emptyList()
    val prefs = Repo.prefs
    return runCatching {
        src.all(kind).filter { prefs.visible(kind, it.categoryId) }.sortedByDescending { it.added }.take(n)
    }.getOrElse {
        runCatching {
            val c = src.categories(kind).firstOrNull { prefs.visible(kind, it.id) } ?: return emptyList()
            src.items(kind, c.id).take(n)
        }.getOrDefault(emptyList())
    }
}

/** Botones de la cabecera de Inicio en la tele: actúan sobre el título que se está viendo arriba. */
@Composable
private fun HeroActions(item: Item, modifier: Modifier = Modifier, onNext: (() -> Unit)? = null) {
    val prefs = Repo.prefs
    val nav = LocalNav.current
    val changes = prefs.changes.intValue
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    // En «Continuar viendo» la cabecera lleva la clave de lo que se dejó a medias, no una ficha
    val resume = remember(changes, item.key) { if (item.kind == Kind.LIVE) prefs.progress(item.id) else null }
    val fav = remember(changes, item.key) { prefs.isFavorite(item.key) }
    fun play() {
        if (busy) return
        val src = Repo.source ?: return
        if (resume != null) {
            nav.push(Screen.Player(PlayRequest(url = resume.url, title = resume.title, key = resume.key, image = resume.image,
                isLive = false, startMs = resume.position, parent = resume.parent)))
            return
        }
        if (item.kind == Kind.MOVIE) {
            nav.push(Screen.Player(PlayRequest(url = src.streamUrl(item), title = item.name, key = item.key, image = item.image,
                isLive = false, startMs = prefs.progress(item.key)?.position ?: 0L)))
            return
        }
        if (item.kind != Kind.SERIES) return
        busy = true
        scope.launch {
            // Series: el capítulo por el que vas o, si no has empezado, el primero
            val eps = runCatching { src.seriesDetails(item) }.getOrNull()?.seasons?.values?.flatten().orEmpty()
            val last = prefs.lastOf(item.key)
            val idx = eps.indexOfFirst { "EP:${it.id}" == last?.key }.coerceAtLeast(0)
            val ep = eps.getOrNull(idx)
            busy = false
            if (ep == null) nav.push(Screen.Detail(item))
            else nav.push(Screen.Player(PlayRequest(url = src.episodeUrl(ep), title = "${item.name} · T${ep.season} E${ep.number}",
                key = "EP:${ep.id}", image = ep.image ?: item.image, isLive = false,
                startMs = if (last?.key == "EP:${ep.id}") last.position else 0L,
                parent = item.key, episodes = eps, episodeIndex = idx, seriesName = item.name)))
        }
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HeroButton(if (busy) "Abriendo…" else if (resume != null) "▶  Continuar" else "▶  Reproducir", "hero-play") { play() }
        if (item.kind != Kind.LIVE) HeroButton(if (fav) "✓  En mi lista" else "+  Mi lista", "hero-fav") { prefs.toggleFavorite(item) }
        // La ficha, también de lo que tienes a medias (al pulsar en «Continuar viendo» se reproduce directamente)
        if (item.kind != Kind.LIVE || (resume != null && hasFicha(resume))) HeroButton("Ver ficha", "hero-info", onRight = onNext) {
            if (resume == null) nav.push(Screen.Detail(item))
            else scope.launch { fichaOf(resume)?.let { nav.push(Screen.Detail(it)) } }
        }
    }
}

@Composable
private fun HeroButton(label: String, key: String, onRight: (() -> Unit)? = null, onClick: () -> Unit) {
    // En el último botón, derecha pasa al siguiente destacado
    val keys = if (onRight == null) Modifier else Modifier.onKeyEvent { ev ->
        if (ev.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_DPAD_RIGHT) return@onKeyEvent false
        if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) onRight()
        true
    }
    Focusable(keys.height(38.dp), key = key, shape = RoundedCornerShape(50), focusScale = 1.03f, onClick = onClick) { f ->
        Box(Modifier.fillMaxHeight().background(if (f) Color.White else Color.White.copy(alpha = 0.16f)).padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center) {
            Text(label, color = if (f) Color.Black else Col.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** TV: mientras no se elige nada, la cabecera va pasando sola por los destacados. */
@Composable
private fun cycling(items: List<Item>, paused: Boolean = false): Item? {
    var i by remember(items) { mutableStateOf(0) }
    // Con el foco en «Reproducir» no se cambia de título: se pondría otro justo al pulsar
    LaunchedEffect(items, paused) {
        if (items.size < 2 || paused) return@LaunchedEffect
        while (true) {
            delay(7000)
            i = (i + 1) % items.size
        }
    }
    return items.getOrNull(i)
}

@Composable
fun BrowseContent(kind: Kind) {
    val src = Repo.source ?: return Message("No hay ninguna lista configurada")
    val d = LocalDims.current
    val prefs = Repo.prefs
    val changes = prefs.changes.intValue
    var hero by remember(kind) { mutableStateOf<Item?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val cats by produceMemo<List<Category>?>("cats-$kind", null, kind, changes, Repo.dataVersion.intValue) {
        try {
            src.categories(kind).filter { prefs.visible(kind, it.id) }.newestFirst()
        } catch (t: Throwable) {
            error = t.message
            emptyList()
        }
    }
    val featured by produceMemo("featured-$kind", emptyList<Item>(), kind, changes, Repo.dataVersion.intValue) { recentOf(kind, 10) }
    val title = if (kind == Kind.MOVIE) "Películas" else "Series"
    var mode by rememberSaveable(kind) {
        mutableStateOf(when {
            !Tmdb.configured() -> "folders"
            // Tele, tablet y móvil: al entrar, siempre Estrenos
            else -> "rel"
        })
    }
    val history = remember(changes, kind) {
        prefs.history().filter { if (kind == Kind.MOVIE) it.key.startsWith("MOVIE:") else it.key.startsWith("EP:") }
    }
    LaunchedEffect(mode, kind) { if (mode == "genre") Tmdb.indexGenres(kind) }

    val c = cats
    when {
        c == null -> Loading()
        c.isEmpty() -> Message(error?.let { "No se pudo cargar: $it" } ?: "No hay contenido en esta sección")
        else -> {
        val rows: LazyListScope.() -> Unit = {
            item(key = "modes") { BrowseModes(kind, mode) { mode = it } }
            if (d.compact) item(key = "all") { AllEntryRow(kind) }
            // En la tele, lo que está a medias sale en Inicio y en «Mi Noir+»: aquí lo primero son los estrenos
            if (!d.tv && history.isNotEmpty()) item(key = "history") { ContinueRow(history, "${kind.name}-h") { hero = it } }
            when (mode) {
                "plat" -> {
                    itemsIndexed(Platforms.main, key = { i, g -> "p$i:$g" }) { _, g ->
                        CategoryRow(kind, Category(Library.PLAT + g, g)) { hero = it }
                    }
                    item(key = "noplat") {
                        CategoryRow(kind, Category(Library.NO_PLAT, if (kind == Kind.MOVIE) "Cine y otras" else "Otras series")) { hero = it }
                    }
                }
                "rel" -> {
                    // Estrenos por fecha de estreno real (lo más reciente primero).
                    // En series, los tramos cuentan el último capítulo emitido.
                    if (kind == Kind.SERIES) {
                        item(key = "rnew") { CategoryRow(kind, Category(Library.REL + "new90", "Series nuevas")) { hero = it } }
                    }
                    item(key = "rw1") { CategoryRow(kind, Category(Library.REL + "w0-7", "Estrenos de esta semana")) { hero = it } }
                    item(key = "rw2") { CategoryRow(kind, Category(Library.REL + "w7-30", "Este mes")) { hero = it } }
                    item(key = "rw3") { CategoryRow(kind, Category(Library.REL + "w30-90", "Últimos 3 meses")) { hero = it } }
                }
                "new" -> {
                    // Lo último que ha subido tu proveedor, por fecha de subida (aunque sean títulos antiguos)
                    item(key = "n1") { CategoryRow(kind, Category(Library.NEW + "0-1", "Últimas 24 horas")) { hero = it } }
                    item(key = "n7") { CategoryRow(kind, Category(Library.NEW + "1-7", "Esta semana")) { hero = it } }
                    item(key = "n30") { CategoryRow(kind, Category(Library.NEW + "7-30", "Este mes")) { hero = it } }
                    item(key = "n90") { CategoryRow(kind, Category(Library.NEW + "30-90", "Últimos 3 meses")) { hero = it } }
                }
                "genre" -> {
                    item(key = "gprog") {
                        val p = Tmdb.genreProgress.value
                        if (p != null) Text(
                            "Clasificando por géneros… ${p.first}/${p.second}. Las filas se completan solas.",
                            color = Col.Sub, fontSize = 12.sp, modifier = Modifier.padding(horizontal = d.edge, vertical = 4.dp),
                        )
                    }
                    val genres = Tmdb.genreNames(kind).entries.toList()
                    itemsIndexed(genres, key = { i, g -> "g$i:${g.key}" }) { _, g ->
                        CategoryRow(kind, Category(Library.GENRE + g.key, g.value)) { hero = it }
                    }
                }
                else -> itemsIndexed(c, key = { i, cat -> "$i:${cat.id}" }) { _, cat ->
                    CategoryRow(kind, cat) { hero = it }
                }
            }
        }
        if (d.tv) CineScreen(rememberFeatured(featured, running = hero == null), hero, title, onTop = { hero = null }, content = rows)
        else HeroList({
            if (d.compact) FeaturedPager(featured)
            else HeroArea(hero ?: cycling(featured), title, "Explora las categorías de tu lista")
        }, rows)
        }
    }
}

/** Tiene ficha (película o serie de tu lista; tus propios vídeos no). */
fun hasFicha(p: com.noirplus.tv.data.Progress) = (p.parent ?: p.key).let { it.startsWith("MOVIE:") || it.startsWith("SERIES:") }

/** La ficha de algo de «Continuar viendo»: la película, o la serie del capítulo. */
suspend fun fichaOf(p: com.noirplus.tv.data.Progress): Item? {
    if (!hasFicha(p)) return null
    val k = p.parent ?: p.key
    val kind = if (k.startsWith("SERIES:")) Kind.SERIES else Kind.MOVIE
    // Si ya no está en la lista, al menos se abre con lo que se guardó
    return runCatching { Repo.source?.all(kind)?.firstOrNull { it.key == k } }.getOrNull()
        ?: Item(id = k.substringAfter(':'), name = p.title.substringBefore(" · T"), image = p.image, kind = kind)
}

/** Fila "Continuar viendo" (Inicio, Películas, Series y Mi Noir+). */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ContinueRow(history: List<com.noirplus.tv.data.Progress>, memPrefix: String, onHero: (Item) -> Unit) {
    val d = LocalDims.current
    val nav = LocalNav.current
    val menu = LocalItemMenu.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column {
        SectionTitle("Continuar viendo")
        TvHorizontalScroll {
        LazyRow(
            contentPadding = PaddingValues(horizontal = d.edge, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(d.gap),
        ) {
            itemsIndexed(history, key = { i, it -> "$i:${it.key}" }) { _, p ->
                WideCard(
                    title = p.title,
                    image = p.image,
                    progress = p.fraction,
                    memKey = "$memPrefix/${p.key}",
                    onFocus = { onHero(Item(id = p.key, name = p.title, image = p.image, kind = Kind.LIVE)) },
                    // Mantener pulsado: ficha, volver a empezar o quitar
                    onLongClick = {
                        menu(MenuTarget(p.title, p.image, "Continuar viendo", favItem = null, rate = null, actions = listOfNotNull(
                            if (hasFicha(p)) "Ir a la ficha" to { scope.launch { fichaOf(p)?.let { nav.push(Screen.Detail(it)) } }; Unit } else null,
                            "Volver a empezar" to {
                                Repo.prefs.removeProgress(p.key)
                                nav.push(Screen.Player(PlayRequest(url = p.url, title = p.title, key = p.key, image = p.image,
                                    isLive = false, startMs = 0, parent = p.parent)))
                            },
                            "Quitar de Continuar viendo" to { Repo.prefs.removeProgress(p.key) },
                        )))
                    },
                    onClick = {
                        nav.push(
                            Screen.Player(
                                PlayRequest(url = p.url, title = p.title, key = p.key, image = p.image,
                                    isLive = false, startMs = p.position, parent = p.parent)
                            )
                        )
                    },
                )
            }
        }
        }
    }
}

/** Pestaña propia "Mi contenido": tus vídeos por series/carpetas, a pantalla completa. */
@Composable
private fun MyContentContent() {
    val prefs = Repo.prefs
    val nav = LocalNav.current
    val changes = prefs.changes.intValue
    val url = prefs.myContentUrl
    val configured = prefs.myContentOn && url.isNotBlank() && prefs.profile.myContent
    val groups by produceState(emptyList<Pair<String, List<Item>>>(), url, changes) {
        value = if (prefs.myContentOn && url.isNotBlank() && prefs.profile.myContent)
            runCatching { com.noirplus.tv.data.MyContent.groups(url) }.getOrDefault(emptyList())
        else emptyList()
    }
    if (!prefs.profile.myContent) { Message("Este perfil no tiene activado «Mi contenido»."); return }
    if (!configured) { Message("Activa «Mi contenido» en Ajustes y pega el enlace de tu índice."); return }
    if (groups.isEmpty()) { Message("Aún no hay nada en tu contenido. En cuanto subas vídeos, aparecerán aquí."); return }
    fun play(item: Item) {
        val u = item.url ?: return
        val p = prefs.progress(item.key)
        nav.push(Screen.Player(PlayRequest(
            url = u, title = item.name, key = item.key, image = item.image,
            isLive = false, startMs = p?.position ?: 0L,
        )))
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)) {
        items(groups, key = { it.first }) { g ->
            Column {
                SectionTitle(g.first, tag = "Mi contenido")
                PosterRow("mct-" + g.first, g.second, {}) { play(it) }
            }
        }
    }
}

/** Pastilla de una opción (Estrenos, Plataformas… y el orden de las listas completas). */
@Composable
fun ModeChip(label: String, sel: Boolean, key: String, requester: FocusRequester?, onClick: () -> Unit) {
    val d = LocalDims.current
    Focusable(Modifier.height(34.dp), key = key, shape = RoundedCornerShape(50), focusScale = 1.06f, focusRequester = requester, onClick = onClick) { focused ->
        Box(
            Modifier.fillMaxHeight()
                .background(when {
                    focused || (sel && !d.tv) -> Color.White
                    sel -> Color.White.copy(alpha = 0.34f)
                    else -> Color.White.copy(alpha = 0.10f)
                })
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = if (focused || (sel && !d.tv)) Color.Black else Col.Text, fontSize = 13.sp,
                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium)
        }
    }
}

/** Selector de vista de Películas/Series: por plataforma, por género o por carpetas del proveedor. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun BrowseModes(kind: Kind, mode: String, onChange: (String) -> Unit) {
    val d = LocalDims.current
    val nav = LocalNav.current
    // Al llegar desde arriba o desde abajo, el foco va a la opción elegida (antes caía en la que quedara más cerca)
    val selFr = remember { FocusRequester() }
    val opts = listOf("rel" to "Estrenos", "plat" to "Plataformas", "genre" to "Géneros", "new" to "Recién subido")
    Row(
        Modifier.fillMaxWidth().then(if (d.tv) Modifier.focusProperties { enter = { selFr } }.focusGroup() else Modifier)
            .padding(start = d.edge, end = d.edge, top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        opts.forEach { (k, label) ->
            val sel = k == mode
            ModeChip(label, sel, "mode-$k", if (sel) selFr else null) { onChange(k) }
        }
        if (!d.compact) {
            // A la derecha y discreto: ver la lista completa (con buscador y orden)
            Spacer(Modifier.weight(1f))
            val label = if (kind == Kind.MOVIE) "Todas las películas" else "Todas las series"
            Focusable(Modifier.height(34.dp), key = "all-${kind.name}", shape = RoundedCornerShape(50), focusScale = 1.06f,
                onClick = { nav.push(Screen.Category(kind, Category(ALL_ID, label), search = false)) }) { focused ->
                Box(
                    Modifier.fillMaxHeight().background(if (focused) Color.White else Color.Transparent).padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Ver " + label.replaceFirstChar { it.lowercase() } + "  ›", color = if (focused) Color.Black else Col.Sub,
                        fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

/** "Buenos días, Jonatan" según la hora. */
@Composable
fun Greeting(modifier: Modifier = Modifier) {
    val name = Repo.prefs.name.takeIf { it.isNotBlank() } ?: return
    val h = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
    val hello = when (h) {
        in 6..13 -> "Buenos días"
        in 14..20 -> "Buenas tardes"
        else -> "Buenas noches"
    }
    Text("$hello, $name", modifier, color = Col.Sub, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
}

/** TV/tablet: cabecera fija y filas debajo. Móvil: la cabecera se desplaza con la lista. */
@Composable
private fun HeroList(hero: @Composable () -> Unit, content: LazyListScope.() -> Unit) {
    val d = LocalDims.current
    val state = rememberLazyListState()
    val top = TvTabs.toTop.intValue
    val seenTop = remember { intArrayOf(top) }
    LaunchedEffect(top) {
        if (d.tv && top != seenTop[0]) { seenTop[0] = top; delay(30); runCatching { state.scrollToItem(0) } }
    }
    if (d.compact) {
        LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = d.bottomPad)) {
            item(key = "hero") { hero() }
            content()
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            hero()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                TvRowScroll {
                    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = d.bottomPad + 120.dp)) { content() }
                }
            }
        }
    }
}
