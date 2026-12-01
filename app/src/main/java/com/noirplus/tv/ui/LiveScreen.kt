package com.noirplus.tv.ui

import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.noirplus.tv.data.Item
import com.noirplus.tv.data.Kind
import com.noirplus.tv.data.PlayRequest
import com.noirplus.tv.data.Repo
import com.noirplus.tv.data.LiveIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip

internal const val FAV = "__fav"
internal const val MPLUS = "__mplus"

/** Todos los canales en directo, por temática y con las calidades juntas (compartido con la Guía). */
@Composable
internal fun liveIndexState(overrides: Map<String, String>, onError: (String?) -> Unit = {}): androidx.compose.runtime.State<LiveIndex.Index?> {
    val src = Repo.source
    val prefs = Repo.prefs
    return produceMemo<LiveIndex.Index?>("live-index", null, Repo.dataVersion.intValue, overrides) {
        try {
            withContext(Dispatchers.Default) {
                val s = src ?: return@withContext LiveIndex.Index(emptyList())
                val cats = s.categories(Kind.LIVE)
                val visible = cats.filter { prefs.visible(Kind.LIVE, it.id) }
                val names = visible.associate { it.id to it.name }
                val all = s.all(Kind.LIVE).filter { it.categoryId in names }
                LiveIndex.build(all, { names[it] }, overrides)
            }
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (t: Throwable) {
            onError(t.message)
            LiveIndex.Index(emptyList())
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LiveContent() {
    val src = Repo.source ?: return Message("No hay ninguna lista configurada")
    val prefs = Repo.prefs
    val nav = LocalNav.current
    val menu = LocalItemMenu.current
    val changes = prefs.changes.intValue
    var error by remember { mutableStateOf<String?>(null) }

    // Todos los canales, ordenados por temática y con las calidades juntas
    val overrides = remember(changes) { prefs.liveThemes() }
    val index by liveIndexState(overrides) { error = it }
    // Guía: «Ahora» en cada canal (se baja de GitHub, no del proveedor)
    val epgV = com.noirplus.tv.data.Epg.version.intValue
    LaunchedEffect(Unit) { com.noirplus.tv.data.Epg.ensure() }
    val clock by androidx.compose.runtime.produceState(System.currentTimeMillis()) {
        while (true) { kotlinx.coroutines.delay(60_000); value = System.currentTimeMillis() }
    }
    val favs = remember(changes) { prefs.favorites().filter { it.kind == Kind.LIVE } }
    val favKeys = remember(favs) { favs.map { it.key }.toSet() }
    val idx = index
    val folders = remember(idx) {
        listOf(FAV to "★  Favoritos", MPLUS to "Movistar+") + (idx?.themes ?: emptyList()).filter { !(prefs.isKids && it.id == "adult") }.map { it.id to it.label }
    }
    // Al entrar en Directo se abre siempre la carpeta Movistar+
    var selected by rememberSaveable { mutableStateOf<String?>(MPLUS) }
    LaunchedEffect(idx, favs.isEmpty()) {
        if (idx != null && folders.none { it.first == selected }) {
            selected = if (favs.isNotEmpty()) FAV else folders.getOrNull(2)?.first ?: FAV
        }
    }
    var country by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(selected) { country = null }

    // Movistar+: el dial de Movistar con la versión más rápida de cada canal (se mide de una en una, una vez por semana)
    var speedVer by remember { mutableIntStateOf(0) }
    val picks = remember(changes) { prefs.mplusPicks() }
    val mplus = remember(idx, speedVer, picks) { idx?.let { com.noirplus.tv.data.MovistarDial.build(it, picks) } ?: emptyList() }
    val dialOf = remember(mplus) { mplus.associate { it.channel.key to it.dial } }
    val entryOf = remember(mplus) { mplus.associateBy { it.channel.key } }
    LaunchedEffect(idx, selected == MPLUS) {
        val i = idx ?: return@LaunchedEffect
        if (selected != MPLUS) return@LaunchedEffect
        val cands = com.noirplus.tv.data.MovistarDial.candidates(i)
        if (com.noirplus.tv.data.LiveSpeed.needsProbe(cands) && com.noirplus.tv.data.LiveSpeed.probe(src, cands)) speedVer++
    }
    val inFolder: List<LiveIndex.Channel> = remember(idx, selected, favs, mplus) {
        when {
            idx == null -> emptyList()
            selected == MPLUS -> mplus.map { it.channel }
            selected == FAV -> favs.map { f ->
                idx.channelOf(f.key) ?: LiveIndex.Channel("-|${f.key}", f.name, null, "other", listOf(f))
            }
            else -> idx.byTheme(selected ?: "")
        }
    }
    val countries = remember(inFolder) {
        inFolder.mapNotNull { it.country }.groupingBy { it }.eachCount().entries
            .sortedWith(compareBy<Map.Entry<String, Int>> { if (it.key == "ES") 0 else 1 }.thenByDescending { it.value })
            .map { it.key }
    }
    // Buscador de canales: a partir de 3 letras busca en todos los canales y se va filtrando mientras escribes
    var query by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val q = normText(query.trim())
    val searching = q.length >= 3
    val channels = remember(inFolder, country, q, idx) {
        if (searching && idx != null) idx.channels.filter { !(prefs.isKids && it.theme == "adult") && normText(it.name).contains(q) }
        else if (country == null) inFolder else inFolder.filter { it.country == country }
    }

    if (idx == null) return Loading()
    if (idx.channels.isEmpty() && favs.isEmpty()) return Message(error?.let { "No se pudo cargar: $it" } ?: "No hay canales en directo en tu lista")

    val d = LocalDims.current
    val asList = prefs.liveView == "list"
    val gridFr = remember { FocusRequester() }
    val gridReady = channels.isNotEmpty()
    val play: (Int) -> Unit = { i ->
        val list = channels.map { it.item }
        val ch = list[i]
        nav.push(
            Screen.Player(
                PlayRequest(url = src.streamUrl(ch), title = ch.name, key = ch.key, image = ch.image,
                    isLive = true, channels = list, channelIndex = i)
            )
        )
    }
    val longPress: (LiveIndex.Channel) -> Unit = { ch ->
        // En Movistar+: cambiar esta versión por otra del mismo canal (HD, FHD, 4K…) si una falla
        val entry = if (selected == MPLUS) entryOf[ch.key] else null
        val swaps = entry?.variants?.filter { it.key != ch.key }?.map { v ->
            "Cambiar por «${v.name}»" to { runCatching { prefs.setMplusPick(entry.dial, v.key) }; Unit }
        } ?: emptyList()
        menu(
            ch.item.menuTarget().copy(
                label = if (entry != null) "Dial ${entry.dial} · ${ch.name}" else "Canal" + (ch.country?.let { " · " + (LiveIndex.COUNTRY_NAMES[it] ?: it) } ?: ""),
                theme = if (entry != null) null else ch.theme,
                onTheme = if (entry != null || ch.key.startsWith("-|")) null else ({ t -> prefs.setLiveTheme(ch.key.substringBefore('#'), t) }),
                actions = swaps,
            )
        )
    }
    val grid: @Composable (Modifier) -> Unit = { mod ->
        when {
            channels.isEmpty() -> Message(
                when {
                    searching -> "Ningún canal se llama así"
                    selected == FAV -> "Aún no tienes canales favoritos.\nMantén pulsado un canal para añadirlo."
                    else -> "No hay canales aquí"
                }, mod)
            asList -> key(selected, country, searching, "list") {
                LazyColumn(
                    mod.focusRequester(gridFr).focusRestorer(),
                    contentPadding = PaddingValues(start = if (d.compact) d.edge else 0.dp, top = 6.dp, end = d.edge, bottom = d.bottomPad),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(channels, key = { i, ch -> "$i:${ch.key}" }) { i, ch ->
                        val dial = if (selected == MPLUS && !searching) dialOf[ch.key] else null
                        val onAir = remember(ch.key, epgV, clock / 60_000) {
                            com.noirplus.tv.data.Epg.of(ch, dial?.let { com.noirplus.tv.data.MovistarDial.names(it) } ?: emptyList())?.at(clock)
                        }
                        ChannelRow(ch, dial ?: (i + 1), ch.main.key in favKeys || ch.alts.any { it.key in favKeys }, "live/$selected/${ch.key}",
                            onAir = onAir, clock = clock, onLongClick = { longPress(ch) }) { play(i) }
                    }
                }
            }
            else -> key(selected, country, searching, "grid") {
                LazyVerticalGrid(
                    columns = if (d.compact) GridCells.Adaptive(104.dp) else GridCells.Adaptive(150.dp),
                    modifier = mod.focusRequester(gridFr).focusRestorer(),
                    contentPadding = PaddingValues(
                        start = if (d.compact) d.edge else 0.dp, top = 6.dp, end = d.edge, bottom = d.bottomPad
                    ),
                    horizontalArrangement = Arrangement.spacedBy(d.gap),
                    verticalArrangement = Arrangement.spacedBy(d.gap),
                ) {
                    itemsIndexed(channels, key = { i, ch -> "$i:${ch.key}" }) { i, ch ->
                        ChannelCard(
                            ch.item,
                            number = if (selected == MPLUS && !searching) dialOf[ch.key] ?: (i + 1) else i + 1,
                            isFav = ch.main.key in favKeys || ch.alts.any { it.key in favKeys },
                            memKey = "live/${selected}/${ch.key}",
                            onLongClick = { longPress(ch) },
                        ) { play(i) }
                    }
                }
            }
        }
    }
    // Barra de arriba: países (si hay varios) y cajas / lista
    val toolbar: @Composable () -> Unit = {
        LazyRow(
            contentPadding = PaddingValues(start = if (d.compact) d.edge else 0.dp, end = d.edge),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (countries.size > 1) {
                item(key = "c-all") { CountryPill("Todos los países", selected = country == null) { country = null } }
                itemsIndexed(countries, key = { _, c -> "c-$c" }) { _, c ->
                    CountryPill(LiveIndex.COUNTRY_NAMES[c] ?: c, selected = country == c) { country = c }
                }
            }
        }
    }
    // Caja del buscador (en la tele se abre con la lupa para que el teclado no salga solo al pasar por encima)
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val searchFr = remember { FocusRequester() }
    val searchBox: @Composable (Modifier) -> Unit = { mod ->
        Row(
            mod.height(40.dp).clip(RoundedCornerShape(50)).background(Col.Surface2).padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, null, tint = Col.Sub, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Buscar canal (3 letras)", color = Col.Sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                androidx.compose.foundation.text.BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = Col.Text, fontSize = 14.sp, fontFamily = Inter),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Col.Text),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { keyboard?.hide() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(searchFr),
                )
            }
            if (query.isNotEmpty()) Box(
                Modifier.size(30.dp).clip(CircleShape).clickable { query = ""; keyboard?.hide() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Close, "Borrar", tint = Col.Sub, modifier = Modifier.size(16.dp)) }
        }
    }
    LaunchedEffect(searchOpen) { if (searchOpen && d.tv) runCatching { kotlinx.coroutines.delay(80); searchFr.requestFocus(); keyboard?.show() } }
    val title = if (searching) "Resultados para «${query.trim()}»" else folders.firstOrNull { it.first == selected }?.second ?: ""

    // Cajas / lista: un icono discreto a la derecha (no parece una pestaña)
    val viewToggle: @Composable () -> Unit = {
        RoundIconButton(if (asList) GridIcon else ListIcon, if (asList) "Ver en cajas" else "Ver en lista") {
            prefs.liveView = if (asList) "grid" else "list"
        }
    }
    val hint = if (d.tv) "OK para ver  ·  Mantén OK pulsado: favoritos y temática"
    else "Desliza para cambiar de temática  ·  Mantén pulsado: favoritos"

    if (d.compact) {
        // Deslizar a izquierda o derecha sobre los canales cambia de temática (como las pestañas de WhatsApp o YouTube)
        val chipsState = rememberLazyListState()
        val curIdx = folders.indexOfFirst { it.first == selected }.coerceAtLeast(0)
        LaunchedEffect(curIdx) { runCatching { chipsState.animateScrollToItem((curIdx - 1).coerceAtLeast(0)) } }
        var dragX by remember { mutableStateOf(0f) }
        val shift by animateFloatAsState(dragX, label = "swipe")
        val density = LocalDensity.current
        val threshold = with(density) { 72.dp.toPx() }
        Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
            LazyRow(
                state = chipsState,
                contentPadding = PaddingValues(horizontal = d.edge),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(folders, key = { i, c -> "$i:${c.first}" }) { _, c ->
                    CategoryChip(c.second, selected = c.first == selected) { selected = c.first; query = "" }
                }
            }
            Spacer(Modifier.height(8.dp))
            toolbar()
            Row(Modifier.fillMaxWidth().padding(start = d.edge, end = d.edge, top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                searchBox(Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                viewToggle()
            }
            Text(if (searching) "${channels.size} canales encontrados" else hint, color = Col.Sub, fontSize = 12.sp,
                modifier = Modifier.padding(start = d.edge, end = d.edge, bottom = 6.dp))
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(folders, curIdx) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val next = when {
                                    dragX <= -threshold -> curIdx + 1
                                    dragX >= threshold -> curIdx - 1
                                    else -> curIdx
                                }
                                if (next != curIdx && next in folders.indices) selected = folders[next].first
                                dragX = 0f
                            },
                            onDragCancel = { dragX = 0f },
                        ) { change, amount ->
                            change.consume()
                            dragX += amount
                        }
                    }
                    .graphicsLayer {
                        translationX = shift * 0.4f
                        alpha = 1f - (kotlin.math.abs(shift) / (threshold * 4)).coerceIn(0f, 0.4f)
                    },
            ) { grid(Modifier.fillMaxSize()) }
        }
        return
    }

    Row(Modifier.fillMaxSize().padding(start = d.edge, top = 12.dp)) {
        // Al bajar desde el menú de arriba se entra en la temática que ya está elegida (antes saltaba a Favoritos)
        val colState = androidx.compose.foundation.lazy.rememberLazyListState()
        val selectedFr = remember { FocusRequester() }
        val selIndex = folders.indexOfFirst { it.first == selected }
        LaunchedEffect(selIndex >= 0) { if (selIndex > 0) runCatching { colState.scrollToItem(selIndex) } }
        LazyColumn(
            Modifier.width(240.dp).fillMaxHeight().focusRestorer {
                if (colState.layoutInfo.visibleItemsInfo.any { it.index == selIndex }) selectedFr else FocusRequester.Default
            },
            state = colState,
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(folders, key = { i, c -> "$i:${c.first}" }) { _, c ->
                CategoryItem(
                    c.second,
                    selected = c.first == selected,
                    focusRequester = if (c.first == selected) selectedFr else null,
                    memKey = "livecat/${c.first}",
                    modifier = Modifier.focusProperties {
                        right = if (gridReady) gridFr else FocusRequester.Default
                    },
                ) { selected = c.first; query = ""; searchOpen = false }
            }
        }
        Spacer(Modifier.width(24.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.fillMaxWidth().padding(end = d.edge), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    color = Col.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (!d.tv || searchOpen || query.isNotEmpty()) {
                    searchBox(Modifier.width(320.dp))
                    Spacer(Modifier.width(8.dp))
                }
                if (d.tv) {
                    RoundIconButton(if (searchOpen || query.isNotEmpty()) Icons.Filled.Close else Icons.Filled.Search,
                        if (searchOpen || query.isNotEmpty()) "Cerrar búsqueda" else "Buscar canal") {
                        if (searchOpen || query.isNotEmpty()) { query = ""; searchOpen = false; keyboard?.hide() } else searchOpen = true
                    }
                    Spacer(Modifier.width(8.dp))
                }
                viewToggle()
            }
            Text(if (searching) "${channels.size} canales encontrados · OK para ver" else hint, color = Col.Sub, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
            if (!searching) toolbar()
            Spacer(Modifier.height(8.dp))
            grid(Modifier.fillMaxSize())
        }
    }
}

/** Canal en modo lista: número, logo, nombre y país. */
@Composable
private fun ChannelRow(ch: LiveIndex.Channel, number: Int, isFav: Boolean, memKey: String, onAir: com.noirplus.tv.data.Epg.Prog? = null,
                       clock: Long = 0L, onLongClick: () -> Unit, onClick: () -> Unit) {
    Focusable(Modifier.fillMaxWidth().height(if (onAir != null) 62.dp else 56.dp), key = memKey, shape = RoundedCornerShape(10.dp), focusScale = 1.02f,
        onLongClick = onLongClick, onClick = onClick) { focused ->
        Row(
            Modifier.fillMaxSize().background(if (focused) Color.White else Col.Surface).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(number.toString(), color = if (focused) Color.Black.copy(alpha = 0.6f) else Col.Sub, fontSize = 13.sp,
                modifier = Modifier.width(36.dp))
            Box(Modifier.width(64.dp).fillMaxHeight().padding(vertical = 6.dp).clip(RoundedCornerShape(6.dp)).background(Col.Surface2),
                contentAlignment = Alignment.Center) {
                if (ch.main.image != null) AsyncImage(ch.main.image, null, contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(4.dp))
            }
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text(ch.name, color = if (focused) Color.Black else Col.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (onAir != null) {
                    Text(onAir.title, color = if (focused) Color.Black.copy(alpha = 0.65f) else Col.Sub, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
                    Box(Modifier.padding(top = 4.dp).width(90.dp).height(2.dp).clip(RoundedCornerShape(50))
                        .background(if (focused) Color.Black.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.15f))) {
                        Box(Modifier.fillMaxWidth(onAir.progress(clock)).fillMaxHeight().background(if (focused) Color.Black else Color.White))
                    }
                }
            }
            if (ch.alts.size > 1) Text(ch.qualityLabel(), color = if (focused) Color.Black.copy(alpha = 0.6f) else Col.Sub, fontSize = 11.sp,
                modifier = Modifier.padding(start = 8.dp))
            ch.country?.let { Text(it, color = if (focused) Color.Black.copy(alpha = 0.6f) else Col.Sub, fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp)) }
            if (isFav) Text("★", color = if (focused) Color.Black else Col.Star, fontSize = 14.sp, modifier = Modifier.padding(start = 10.dp))
        }
    }
}

private fun LiveIndex.Channel.qualityLabel(): String = when {
    bestQ >= 40 -> "4K"
    bestQ >= 30 -> "FHD"
    bestQ >= 20 -> "HD"
    else -> "SD"
}

@Composable
internal fun CategoryChip(name: String, selected: Boolean, onClick: () -> Unit) {
    Focusable(shape = RoundedCornerShape(50), focusScale = 1f, onClick = onClick) { focused ->
        Text(
            name,
            Modifier
                .background(if (selected || focused) Color.White else Col.Surface2)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            color = if (selected || focused) Color.Black else Col.Text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun CategoryItem(name: String, selected: Boolean, memKey: String, modifier: Modifier = Modifier,
                         focusRequester: FocusRequester? = null, onFocus: () -> Unit) {
    Focusable(
        modifier.fillMaxWidth(),
        key = memKey,
        focusRequester = focusRequester,
        shape = RoundedCornerShape(8.dp),
        focusScale = 1f,
        border = false,
        onFocus = onFocus,
        onClick = onFocus,
    ) { focused ->
        Text(
            name,
            Modifier
                .fillMaxWidth()
                .background(
                    when {
                        focused -> Color.White
                        selected -> Col.Surface
                        else -> Color.Transparent
                    }
                )
                .padding(horizontal = 14.dp, vertical = 9.dp),
            color = when {
                focused -> Color.Black
                selected -> Col.Text
                else -> Col.Sub
            },
            fontSize = 14.sp,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ChannelCard(
    ch: Item,
    number: Int,
    isFav: Boolean,
    memKey: String,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    Column {
        Focusable(
            Modifier.fillMaxWidth().aspectRatio(16f / 10f),
            key = memKey,
            focusScale = 1.06f,
            onLongClick = onLongClick,
            onClick = onClick,
        ) {
            Box(Modifier.fillMaxSize().background(Col.Surface))
            Text(
                ch.name, Modifier.align(Alignment.Center).padding(8.dp),
                color = Col.Sub, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 3,
            )
            if (ch.image != null) {
                AsyncImage(
                    model = ch.image, contentDescription = ch.name, contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().background(Col.Surface2).padding(14.dp),
                )
            }
            Text(
                number.toString(),
                Modifier.align(Alignment.TopStart).padding(6.dp),
                color = Col.Sub, fontSize = 11.sp,
            )
            if (isFav) {
                Text("★", Modifier.align(Alignment.TopEnd).padding(6.dp), color = Col.Star, fontSize = 14.sp)
            }
        }
        Text(
            ch.name, color = Col.Sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp),
        )
    }
}


/** Filtro de país: pastilla pequeña con borde, distinta de las pestañas de temática. */
@Composable
private fun CountryPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Focusable(Modifier.height(30.dp), shape = RoundedCornerShape(50), focusScale = 1.05f, onClick = onClick) { focused ->
        Box(
            Modifier.fillMaxHeight()
                .background(if (focused) Color.White else if (selected) Color.White.copy(alpha = 0.16f) else Color.Transparent, RoundedCornerShape(50))
                .border(1.dp, if (selected || focused) Color.White.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = if (focused) Color.Black else if (selected) Col.Text else Col.Sub, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}
