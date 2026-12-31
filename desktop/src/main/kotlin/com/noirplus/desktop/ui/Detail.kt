package com.noirplus.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.noirplus.desktop.data.*
import kotlinx.coroutines.launch

@Composable
fun DetailScreen(item: Item) {
    if (item.kind == Kind.SERIES) SeriesDetail(item) else MovieDetail(item)
}

@Composable
private fun Header(item: Item, d: Details?, extra: String?) {
    val nav = LocalNav.current
    Text("‹  Volver", color = Col.Sub, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { nav.pop() }
        .pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 10.dp, vertical = 6.dp))
    TitleArt(item.name, rememberArt(item, d?.tmdbId), maxW = 460.dp, maxH = 118.dp, fontSize = 44, modifier = Modifier.padding(top = 14.dp))
    // Fecha de estreno en lugar de la duración (TMDB; si no, la del proveedor)
    LaunchedEffect(item.kind) { if (item.kind != Kind.LIVE) runCatching { Tmdb.allCatalogs(item.kind) } }
    val tv = Tmdb.version.intValue
    val release = remember(item.key, d, tv) { Tmdb.releaseLabel(item, d) }
    // Películas: fecha en cines y fecha en plataformas
    val dates by produceState<Pair<Int, Int>?>(null, item.key, d?.tmdbId) { value = Imdb.movieDates(item, d?.tmdbId) }
    val movieLine = remember(dates, tv) {
        dates?.let { (cine, dig) ->
            val since = Tmdb.platformSince(item)
            val added = if (item.added > 0) java.time.Instant.ofEpochMilli(if (item.added > 100_000_000_000L) item.added else item.added * 1000)
                .atZone(java.time.ZoneId.systemDefault()).toLocalDate().let { it.year * 10000 + it.monthValue * 100 + it.dayOfMonth } else 0
            val parts = mutableListOf<String>()
            if (cine > 0) Tmdb.fmtDay(cine)?.let { parts += "Estreno en cines: $it" }
            // El día en que entró en la plataforma; si no, el estreno digital de TMDB; si no, cuándo la subió tu proveedor
            when {
                since != null -> Tmdb.fmtDay(since.second)?.let { parts += "En ${since.first}: $it" }
                dig > 0 -> Tmdb.fmtDay(dig)?.let { parts += (if (parts.isEmpty()) "Estreno en plataformas: " else "En plataformas: ") + it }
                cine in 1 until added -> Tmdb.fmtDay(added)?.let { parts += "En tu lista: $it" }
            }
            parts.takeIf { it.isNotEmpty() }?.joinToString("   ·   ")
        }
    }
    val meta = listOfNotNull(movieLine ?: release?.let { "Estreno: $it" }, extra, d?.genre).filter { it.isNotBlank() }.joinToString("   ·   ")
    if (meta.isNotBlank()) Text(meta, color = Col.Sub, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
    // Nota de IMDb (en lugar de la valoración del proveedor)
    val imdb by produceState(Imdb.cached(item), item.key, d?.tmdbId) { value = Imdb.score(item, d?.tmdbId) ?: value }
    imdb?.let { s ->
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("★", color = Color(0xFFF5C518), fontSize = 17.sp)
            Text(String.format("%.1f", s.rating), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 6.dp))
            Text("/10  ·  " + s.votesText, color = Col.Sub, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
        }
    }
    (d?.plot ?: item.plot)?.let {
        Text(it, color = Col.Text.copy(alpha = 0.88f), fontSize = 16.sp, lineHeight = 23.sp, maxLines = 6, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 16.dp).widthIn(max = 720.dp))
    }
    // En qué plataformas está (según TMDB)
    val plats by produceState(emptyList<String>(), item.key) {
        if (item.kind != Kind.LIVE) { runCatching { Tmdb.allCatalogs(item.kind) }; value = Tmdb.platformsOf(item) }
    }
    if (plats.isNotEmpty()) {
        Text("Disponible en " + plats.joinToString(" · "), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 12.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.12f))
                .padding(horizontal = 12.dp, vertical = 6.dp))
    }
    // Cada nombre lleva a lo que tienes suyo en tu lista
    fun names(t: String?) = t.orEmpty().split(',', ';').map { it.trim() }.filter { it.length > 2 }.distinct()
    val people by produceState(names(d?.director).take(2) to names(d?.cast).take(12), item.key, d) {
        var (dir, cast) = names(d?.director).take(2) to names(d?.cast).take(12)
        if (d != null && cast.isEmpty()) (d.tmdbId?.takeIf { it.isNotBlank() && it != "0" } ?: item.tmdb?.takeIf { it.isNotBlank() && it != "0" })?.let { id ->
            Imdb.upExtra(if (item.kind == Kind.SERIES) "tv" else "movie", id)?.let { x -> cast = x.cast; if (dir.isEmpty()) dir = names(x.director) }
        }
        value = dir to cast
    }
    PeopleLine("Reparto", people.second)
    PeopleLine("Dirección", people.first)
}

@Composable
private fun PeopleLine(label: String, names: List<String>) {
    if (names.isEmpty()) return
    val nav = LocalNav.current
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(Modifier.padding(top = 10.dp).widthIn(max = 720.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Col.Sub, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp, end = 4.dp))
        names.forEach { n ->
            Text(n, color = Col.Text.copy(alpha = 0.9f), fontSize = 13.sp, maxLines = 1, modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f))
                .clickable { nav.push(Screen.Person(null, n)) }.pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 11.dp, vertical = 5.dp))
        }
    }
}

@Composable
private fun MovieDetail(item: Item) {
    val src = Repo.source ?: return
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val changes = Store.changes.intValue
    val details by produceState<Details?>(null, item.key) { value = runCatching { src.movieDetails(item) }.getOrNull() }
    val progress = remember(changes) { Store.progress(item.key) }
    val fav = remember(changes) { Store.isFavorite(item) }
    fun play(start: Long) = nav.push(Screen.Player(PlayRequest(url = src.streamUrl(item), title = item.name, key = item.key,
        image = item.image, isLive = false, startMs = start, askResume = false)))

    Box(Modifier.fillMaxSize()) {
        DetailBackdrop(item, details)
        Column(Modifier.fillMaxSize().padding(start = 48.dp, top = 40.dp, end = 48.dp)) {
            Header(item, details, "Película")
            Row(Modifier.padding(top = 26.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (progress != null) {
                    NButton("▶  Continuar (${fmtTime(progress.position)})", primary = true) { play(progress.position) }
                    NButton("Desde el principio") { play(0) }
                } else NButton("▶  Reproducir", primary = true) { play(0) }
                NButton(if (fav) "✓  En mi lista" else "+  Mi lista") { Store.toggleFavorite(item) }
                NButton("Tráiler") {
                    scope.launch {
                        val url = Imdb.trailerUrl("movie", details?.tmdbId ?: "", item.name)
                        runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
                    }
                }
            }
            // Resto de la saga que tienes en tu lista (sin título, para que quede limpio)
            val saga by produceState(emptyList<Item>(), item.key, details?.tmdbId) {
                value = runCatching { Library.saga(item, details?.tmdbId) }.getOrDefault(emptyList())
            }
            val rest = saga.filter { it.key != item.key }
            if (rest.isNotEmpty()) {
                Spacer(Modifier.height(30.dp))
                ScrollRow(rest, { it.key }) { s -> PosterCard(s, width = 132.dp) { nav.push(Screen.Detail(s)) } }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeriesDetail(item: Item) {
    val src = Repo.source ?: return
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val changes = Store.changes.intValue
    var failed by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val sd by produceState<SeriesDetails?>(null, item.key, attempt) {
        failed = false; errorMsg = null
        val res = runCatching { src.seriesDetails(item) }
        res.exceptionOrNull()?.let { e ->
            errorMsg = e.message ?: "Error desconocido"
            com.noirplus.desktop.data.ErrorLog.note("Capítulos de serie", e)
        }
        val r = res.getOrNull()
        if (r == null) failed = true
        value = r
    }
    val fav = remember(changes) { Store.isFavorite(item) }
    val seasons = sd?.seasons?.keys?.toList().orEmpty()
    val history = remember(changes) { Store.history() }
    val last = remember(history) { history.firstOrNull { it.parent == item.key } }
    val allEps = remember(sd) { sd?.seasons?.values?.flatten().orEmpty() }
    // Capítulo por el que vas: la ficha se abre en su temporada y lo deja marcado (y te sigue si avanzas viéndola)
    val at = remember(allEps, last?.key) { last?.let { l -> allEps.firstOrNull { "EP:${it.id}" == l.key } } }
    var season by remember(sd) { mutableStateOf(at?.season?.takeIf { it in seasons } ?: seasons.firstOrNull() ?: 1) }
    LaunchedEffect(sd, at?.id) {
        val e = at ?: return@LaunchedEffect
        val key = sd?.seasons?.entries?.firstOrNull { (_, l) -> l.any { it.id == e.id } } ?: return@LaunchedEffect
        season = key.key
    }

    fun playEp(ep: Episode, start: Long) {
        val idx = allEps.indexOf(ep)
        nav.push(Screen.Player(PlayRequest(url = src.episodeUrl(ep), title = "${item.name} · T${ep.season} E${ep.number}",
            key = "EP:${ep.id}", image = ep.image ?: item.image, isLive = false, startMs = start, parent = item.key,
            episodes = allEps, episodeIndex = idx, seriesName = item.name)))
    }

    Box(Modifier.fillMaxSize()) {
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        DetailBackdrop(item, sd?.details) {
            if (listState.firstVisibleItemIndex > 0) 0.72f else (listState.firstVisibleItemScrollOffset / 700f).coerceIn(0f, 0.72f)
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 48.dp, top = 40.dp, end = 48.dp, bottom = 40.dp)) {
            item {
                Header(item, sd?.details, if (seasons.isNotEmpty()) "${seasons.size} temporada" + (if (seasons.size > 1) "s" else "") else "Serie")
                Row(Modifier.padding(top = 26.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val first = allEps.firstOrNull()
                    if (last != null) NButton("▶  Continuar · " + last.title.substringAfterLast("· "), primary = true) {
                        nav.push(Screen.Player(PlayRequest(url = last.url, title = last.title, key = last.key, image = last.image, isLive = false,
                            startMs = last.position, parent = item.key, episodes = allEps,
                            episodeIndex = allEps.indexOfFirst { "EP:${it.id}" == last.key }, seriesName = item.name, askResume = false)))
                    } else if (first != null) NButton("▶  Ver T${first.season} E${first.number}", primary = true) { playEp(first, 0) }
                    NButton(if (fav) "✓  En mi lista" else "+  Mi lista") { Store.toggleFavorite(item) }
                    NButton("Tráiler") {
                        scope.launch {
                            val url = Imdb.trailerUrl("tv", sd?.details?.tmdbId ?: "", item.name)
                            runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
                        }
                    }
                }
                Spacer(Modifier.height(28.dp))
                when {
                    sd == null && !failed -> Text("Cargando episodios…", color = Col.Sub)
                    seasons.isEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("No se han podido cargar los capítulos", color = Col.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        errorMsg?.let { Text(it, color = Col.Sub, fontSize = 13.sp) }
                        NButton("Reintentar") { attempt++ }
                    }
                    // En varias líneas: así se ven todas (una fila de lado no se puede mover con la rueda del ratón)
                    else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        seasons.forEach { s ->
                            val sel = s == season
                            Text("Temporada $s", color = if (sel) Color.Black else Col.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) Color.White else Color.White.copy(alpha = 0.1f))
                                    .clickable { season = s }.pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 16.dp, vertical = 8.dp))
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            items(sd?.seasons?.get(season).orEmpty(), key = { it.id }) { ep ->
                val p = history.firstOrNull { it.key == "EP:${ep.id}" }
                EpisodeRow(ep, item, p, ep.id == at?.id) { playEp(ep, p?.position ?: 0L) }
            }
        }
    }
}

@Composable
private fun EpisodeRow(ep: Episode, series: Item, progress: Progress?, current: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().widthIn(max = 980.dp).padding(vertical = 5.dp).clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = if (hovered) 0.10f else if (current) 0.06f else 0f))
            .hoverable(src).clickable(interactionSource = src, indication = null) { onClick() }.pointerHoverIcon(PointerIcon.Hand).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(220.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Col.Surface2)
            .then(if (hovered) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier)) {
            (ep.image ?: series.image)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            Text("▶", color = Color.White, fontSize = 22.sp, modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 4.dp))
            if (progress != null) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.3f))) {
                Box(Modifier.fillMaxWidth(progress.fraction).fillMaxHeight().background(Color.White))
            }
        }
        Column(Modifier.padding(start = 18.dp).weight(1f)) {
            val t = cleanEpTitle(ep.title, series.name).ifBlank { "Episodio ${ep.number}" }
            Text("${ep.number}. $t", color = Col.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (current) Text("Vas por aquí", color = Color(0xFFE8B04F), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 3.dp))
            ep.duration?.let { Text(it, color = Col.Sub, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp)) }
            ep.plot?.let { Text(it, color = Col.Sub, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp)) }
        }
    }
}

/** Quita el nombre de la serie (aunque lleve "(2026)") y el "SxxExx": deja solo el título del episodio. */
private fun cleanEpTitle(title: String, series: String): String {
    var t = title.trim()
    val base = series.replace(Regex("\\s*\\([^)]*\\)\\s*$"), "").trim()
    if (base.isNotEmpty() && t.startsWith(base, ignoreCase = true)) t = t.substring(base.length)
    Regex("S\\d+\\s*E\\d+", RegexOption.IGNORE_CASE).find(t)?.let { m ->
        val after = t.substring(m.range.last + 1).trim(' ', '-', ':', '|', '·')
        if (after.isNotEmpty()) t = after
    }
    return t.trim(' ', '-', ':', '|', '·')
}
