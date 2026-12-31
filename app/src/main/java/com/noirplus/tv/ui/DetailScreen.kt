package com.noirplus.tv.ui

import androidx.compose.foundation.lazy.itemsIndexed
import kotlinx.coroutines.launch
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.noirplus.tv.data.Details
import com.noirplus.tv.data.Episode
import com.noirplus.tv.data.Item
import com.noirplus.tv.data.Kind
import com.noirplus.tv.data.Library
import com.noirplus.tv.data.PlayRequest
import com.noirplus.tv.data.Progress
import com.noirplus.tv.data.Repo
import com.noirplus.tv.data.Tmdb
import com.noirplus.tv.data.SeriesDetails
import kotlinx.coroutines.delay

@Composable
fun DetailScreen(item: Item) {
    if (item.kind == Kind.SERIES && item.url == null) SeriesDetail(item) else MovieDetail(item)
}

private fun fmt(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format("%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
    else String.format("%d:%02d", s / 60, s % 60)
}

/** Quita el nombre de la serie y el "S01E02" que muchos paneles ponen en el título. */
internal fun cleanTitle(title: String, series: String): String {
    var t = title.trim()
    // Nombre de la serie al principio, aunque lleve "(2026)" u otro sufijo entre paréntesis.
    val base = series.replace(Regex("\\s*\\([^)]*\\)\\s*$"), "").trim()
    if (base.isNotEmpty() && t.startsWith(base, ignoreCase = true)) t = t.substring(base.length)
    // "SxxExx" en cualquier posición: el título real del episodio es lo que va DESPUÉS.
    Regex("S\\d+\\s*E\\d+", RegexOption.IGNORE_CASE).find(t)?.let { m ->
        val after = t.substring(m.range.last + 1).trim(' ', '-', ':', '|', '·')
        if (after.isNotEmpty()) t = after
    }
    t = t.trim(' ', '-', ':', '|', '·')
    return t.ifEmpty { title }
}

// ───────────────────────────── Piezas TV ─────────────────────────────

@Composable
private fun TvInfo(item: Item, details: Details?) {
    if (LocalDims.current.tv) {
        val art = rememberArt(item, details?.tmdbId)
        TitleArt(item.name, art.art, art.ready, maxW = 400.dp, maxH = 104.dp, fontSize = 38)
    } else Reveal(60) {
        Text(item.name, color = Col.Text, fontFamily = InterDisplay, fontSize = 38.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 42.sp, letterSpacing = (-1).sp)
    }
    val catV = Tmdb.catalogsVersion.intValue
    val release = remember(item.key, details, catV) { Tmdb.releaseLabel(item, details) }
    // Películas: fecha en cines y fecha en plataformas (si TMDB las tiene)
    val movieLine by androidx.compose.runtime.produceState<String?>(null, item.key, details?.tmdbId, catV) {
        value = runCatching { Tmdb.movieReleaseLine(item, details) }.getOrNull()
    }
    MetaLine(
        year = movieLine ?: release?.let { "Estreno: $it" },
        rating = details?.rating ?: item.rating,
        genre = null,
        duration = null,
        modifier = Modifier.padding(top = 10.dp),
    )
    GenreChips(details?.genre, Modifier.padding(top = 10.dp))
    PlatformBadge(item, Modifier.padding(top = 10.dp))
    val plot = details?.plot ?: item.plot
    if (plot != null) {
        Text(plot, color = Col.Text.copy(alpha = 0.88f), fontSize = 14.sp, lineHeight = 20.sp, maxLines = 4,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
    }
    val credits = listOfNotNull(details?.director?.let { "Dirección: $it" }, details?.cast?.let { "Reparto: $it" })
    credits.forEach {
        Text(it, color = Col.Sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun SeasonChip(label: String, selected: Boolean, memKey: String, onFocus: () -> Unit) {
    // Antes la temporada se seleccionaba solo con pasar el foco por encima, y al bajar con el mando
    // se cambiaba sin querer. Ahora solo cambia al PULSAR (onClick), no al enfocar.
    Focusable(key = memKey, shape = RoundedCornerShape(50), focusScale = 1f, onClick = onFocus) { focused ->
        Text(
            label,
            Modifier
                .background(
                    when {
                        focused -> Color.White
                        selected -> Col.GlassStrong
                        else -> Col.Glass
                    }
                )
                .padding(horizontal = 16.dp, vertical = 7.dp),
            color = if (focused) Color.Black else Col.Text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

// ───────────────────────────── Piezas móvil ─────────────────────────────

/** Imagen grande arriba, título centrado, datos, estrellas y géneros. */
@Composable
private fun PhoneHeader(item: Item, details: Details?, extra: String? = null) {
    val nav = LocalNav.current
    // La imagen ocupa la parte de arriba y el bloque de texto empieza por encima de su borde inferior,
    // un poco por encima de la mitad de la pantalla. La imagen se oscurece antes para leer bien el título.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val imageH = maxWidth / 0.92f
        val lift = 100.dp
        Box(Modifier.fillMaxWidth().height(imageH)) {
            AsyncImage(
                model = details?.backdrop ?: item.image, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.45f),
                        0.18f to Color.Transparent,
                        0.38f to Col.Bg.copy(alpha = 0.15f),
                        0.55f to Col.Bg.copy(alpha = 0.6f),
                        0.7f to Col.Bg.copy(alpha = 0.88f),
                        0.85f to Col.Bg,
                        1f to Col.Bg,
                    )
                )
            )
            Box(
                Modifier.padding(12.dp).size(40.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).clickable { nav.pop() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = Color.White) }
        }
    Column(
        Modifier.fillMaxWidth().padding(top = imageH - lift).padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Reveal(80) {
            Text(
                item.name, color = Col.Text, fontFamily = InterDisplay, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, lineHeight = 34.sp, letterSpacing = (-0.8).sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val catV = Tmdb.catalogsVersion.intValue
        val release = remember(item.key, details, catV) { Tmdb.releaseLabel(item, details) }
        val movieLine by androidx.compose.runtime.produceState<String?>(null, item.key, details?.tmdbId, catV) {
            value = runCatching { Tmdb.movieReleaseLine(item, details) }.getOrNull()
        }
        val parts = listOfNotNull(movieLine ?: release?.let { "Estreno: $it" }, extra)
        if (parts.isNotEmpty()) {
            Text(parts.joinToString("   |   "), color = Col.Sub, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
        }
        StarRow(details?.rating ?: item.rating, size = 20.dp, modifier = Modifier.padding(top = 12.dp))
        GenreChips(details?.genre, Modifier.padding(top = 12.dp), max = 3)
        PlatformBadge(item, Modifier.padding(top = 10.dp))
    }
    }
}

@Composable
private fun IconLabel(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.width(84.dp).clip(RoundedCornerShape(10.dp)).clickable { onClick() }.padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = Col.Text, modifier = Modifier.size(28.dp))
        Text(label, color = Col.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Mi lista · botón grande de reproducir · Tráiler (la información se ve siempre entera) */
@Composable
private fun PhoneActions(fav: Boolean, onFav: () -> Unit, onPlay: () -> Unit, onInfo: () -> Unit, playHint: String?, onTrailer: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 22.dp, start = 20.dp, end = 20.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconLabel(if (fav) Icons.Filled.Check else Icons.Filled.Add, "Mi lista", onFav)
        Box(
            Modifier.size(68.dp).clip(CircleShape).background(Color.White).clickable { onPlay() },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.PlayArrow, "Reproducir", tint = Color.Black, modifier = Modifier.size(40.dp)) }
        IconLabel(TrailerIcon, "Tráiler", onTrailer)
    }
    if (playHint != null) {
        Text(playHint, color = Col.Sub, fontSize = 12.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    }
}

@Composable
private fun PhonePlot(details: Details?, item: Item, expanded: Boolean, crew: (() -> Unit)?) {
    val plot = details?.plot ?: item.plot ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp).animateContentSize()) {
        Text(plot, color = Col.Text.copy(alpha = 0.9f), fontSize = 14.sp, lineHeight = 20.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
        if (expanded) {
            listOfNotNull(details?.director?.let { "Dirección: $it" }, details?.cast?.let { "Reparto: $it" }).forEach {
                Text(it, color = Col.Sub, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
            }
            crew?.let { ActionButton("Ver qué más tienes suyo", modifier = Modifier.padding(top = 12.dp)) { it() } }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeRow(ep: Episode, seriesName: String, fallbackImage: String?, progress: Progress?, onLongClick: () -> Unit, onClick: () -> Unit) {
    val mine = Repo.prefs.let { p -> remember(p.changes.intValue) { p.rating("EP:${ep.id}")?.stars } }
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = onLongClick, onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.width(136.dp).aspectRatio(16f / 9f).clip(CardShape).background(Col.Surface)) {
            AsyncImage(model = ep.image ?: fallbackImage, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(
                Modifier.align(Alignment.Center).size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
            val f = progress?.fraction ?: 0f
            if (f > 0f) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.3f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(Color.White))
                }
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text("${ep.number}. ${cleanTitle(ep.title, seriesName)}", color = Col.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
            ep.plot?.let {
                Text(it, color = Col.Sub, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp))
            }
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                ep.duration?.let { Text(it, color = Col.Sub, fontSize = 11.sp, modifier = Modifier.padding(end = 8.dp)) }
                if (mine != null) {
                    HalfStars(mine, size = 11.dp, gap = 1.dp)
                    Text(fmtStars(mine), color = Col.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

/** Fondo de la ficha: en la tele, la imagen a pantalla completa de la portada. */
@Composable
private fun TvBackdrop(item: Item, details: Details?) {
    if (!LocalDims.current.tv) return Backdrop(details?.backdrop ?: item.image)
    val art = rememberArt(item, details?.tmdbId)
    val url = art.art?.backdrop ?: if (art.ready) details?.backdrop ?: item.image else null
    CinePhoto(url, zoom = false, modifier = Modifier.fillMaxSize())
    CineShade(Modifier.fillMaxSize(), bottomFrom = 0.38f, bottomTo = 0.92f)
}

// ───────────────────────────── Película ─────────────────────────────

@Composable
private fun MovieDetail(item: Item) {
    val src = Repo.source ?: return Message("No hay ninguna lista configurada")
    val prefs = Repo.prefs
    val nav = LocalNav.current
    val mem = LocalFocusMemory.current
    val d = LocalDims.current
    val changes = prefs.changes.intValue
    val details by produceState<Details?>(null) { value = runCatching { src.movieDetails(item) }.getOrNull() }
    val trailer = rememberTrailer(item) { details?.tmdbId }
    val crew = rememberCrew(item, details)
    val progress = remember(changes) { prefs.progress(item.key) }
    val fav = remember(changes) { prefs.isFavorite(item.key) }
    val playFr = remember { FocusRequester() }
    val rate = LocalRate.current
    val mine = remember(changes) { prefs.rating(item.key) }
    var hasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!d.tv) return@LaunchedEffect
        delay(if (mem.restore) 600 else 120)
        if (!hasFocus) runCatching { playFr.requestFocus() }
    }

    fun play(start: Long) {
        nav.push(
            Screen.Player(
                PlayRequest(url = src.streamUrl(item), title = item.name, key = item.key, image = item.image,
                    isLive = false, startMs = start, askResume = false)
            )
        )
    }

    if (d.compact) {
        val expanded = true
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            PhoneHeader(item, details, extra = "Película")
            PhoneActions(
                fav = fav,
                onFav = { prefs.toggleFavorite(item) },
                onPlay = { play(progress?.position ?: 0L) },
                onInfo = {},
                playHint = progress?.let { "Continuar desde ${fmt(it.position)}" },
                onTrailer = trailer,
            )
            Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
                if (prefs.ratingsEnabled) MyRatingLine(item.key, { rate(item.rateTarget()) })
            }
            PhonePlot(details, item, expanded, crew)
            if (progress != null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    ActionButton("Ver desde el principio") { play(0) }
                }
            }
            // Resto de la saga que tienes en tu lista (sin título)
            val saga by produceState(emptyList<Item>(), item.key, details?.tmdbId) {
                value = runCatching { Library.saga(item, details?.tmdbId) }.getOrDefault(emptyList())
            }
            val rest = saga.filter { it.key != item.key }
            if (rest.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 18.dp, start = d.edge, end = d.edge),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    rest.forEach { s ->
                        PosterCard(s, memKey = "saga-c/${item.key}/${s.key}", width = 108.dp, onFocus = {}) { nav.push(Screen.Detail(s)) }
                    }
                }
            }
        }
        return
    }

    Box(Modifier.fillMaxSize().onFocusChanged { hasFocus = it.hasFocus }) {
        TvBackdrop(item, details)
        Column(
            Modifier.fillMaxWidth(0.88f).verticalScroll(rememberScrollState())
                .padding(start = d.edge + 8.dp, top = 56.dp, end = 24.dp, bottom = 32.dp)
        ) {
            Column(Modifier.fillMaxWidth(0.62f)) { TvInfo(item, details) }
            Spacer(Modifier.height(24.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (progress != null) {
                    ActionButton("▶  Continuar (${fmt(progress.position)})", primary = true, key = "d-play", focusRequester = playFr) {
                        play(progress.position)
                    }
                    ActionButton("Desde el principio", key = "d-restart") { play(0) }
                } else {
                    ActionButton("▶  Reproducir", primary = true, key = "d-play", focusRequester = playFr) { play(0) }
                }
                ActionButton(if (fav) "✓  En mi lista" else "+  Mi lista", key = "d-fav") { prefs.toggleFavorite(item) }
                if (prefs.ratingsEnabled) ActionButton(mine?.let { "Tu nota ${fmtStars(it.stars)} ★" } ?: "Valorar", key = "d-rate") { rate(item.rateTarget()) }
                ActionButton("Tráiler", key = "d-trailer") { trailer() }
                crew?.let { ActionButton("Reparto", key = "d-crew") { it() } }
            }
            // Resto de la saga que tienes en tu lista (sin título, para que quede limpio)
            val saga by produceState(emptyList<Item>(), item.key, details?.tmdbId) {
                value = runCatching { Library.saga(item, details?.tmdbId) }.getOrDefault(emptyList())
            }
            val rest = saga.filter { it.key != item.key }
            if (rest.isNotEmpty()) {
                Spacer(Modifier.height(30.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    rest.forEach { s ->
                        PosterCard(s, memKey = "saga/${item.key}/${s.key}", width = d.poster * 0.82f, onFocus = {}) { nav.push(Screen.Detail(s)) }
                    }
                }
            }
        }
    }
}

// ───────────────────────────── Serie ─────────────────────────────

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SeriesDetail(item: Item) {
    val src = Repo.source ?: return Message("No hay ninguna lista configurada")
    val prefs = Repo.prefs
    val nav = LocalNav.current
    val mem = LocalFocusMemory.current
    val d = LocalDims.current
    val changes = prefs.changes.intValue
    var failed by remember { mutableStateOf(false) }
    val sd by produceState<SeriesDetails?>(null) {
        val r = runCatching { src.seriesDetails(item) }.getOrNull()
        if (r == null) failed = true
        value = r
    }
    val trailer = rememberTrailer(item) { sd?.details?.tmdbId }
    val crew = rememberCrew(item, sd?.details)
    val seasons = sd?.seasons?.keys?.toList() ?: emptyList()
    var season by rememberSaveable { mutableIntStateOf(-1) }
    val last = remember(changes) { prefs.lastOf(item.key) }
    // Se abre en la temporada por la que vas (y cambia sola si has pasado a la siguiente viendo capítulos)
    var seenLast by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(seasons, last?.key) {
        if (seasons.isEmpty()) return@LaunchedEffect
        val cur = last?.key?.let { k -> sd?.seasons?.entries?.firstOrNull { e -> e.value.any { "EP:${it.id}" == k } }?.key }
        if (cur != null && seenLast != last?.key) { season = cur; seenLast = last?.key.orEmpty() }
        else if (season !in seasons) season = seasons.first()
    }
    val fav = remember(changes) { prefs.isFavorite(item.key) }
    val progressMap = remember(changes) { prefs.history().associateBy { it.key } }
    val episodes = sd?.seasons?.get(season) ?: emptyList()
    val first = sd?.seasons?.values?.firstOrNull()?.firstOrNull()
    val playFr = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!d.tv) return@LaunchedEffect
        delay(if (mem.restore) 700 else 150)
        if (!hasFocus) runCatching { playFr.requestFocus() }
    }

    // Los capítulos llegan un poco después: si el foco esperaba en «Mi lista», pasa a «Ver» o «Continuar»
    LaunchedEffect(first != null) {
        if (!d.tv || first == null || mem.restore) return@LaunchedEffect
        delay(60)
        if (!hasFocus || (mem.last == "s-fav" && !com.noirplus.tv.KeyClock.arrowRecently())) runCatching { playFr.requestFocus() }
    }

    val queue = remember(sd) { sd?.seasons?.values?.flatten() ?: emptyList() }
    val rate = LocalRate.current
    val menu = LocalItemMenu.current
    fun epTarget(ep: Episode) = RateTarget(
        "EP:${ep.id}", "${item.name} · T${ep.season} E${ep.number} · ${cleanTitle(ep.title, item.name)}",
        ep.image ?: item.image, item, "Episodio",
    )
    // Episodio: valorar el episodio y, de paso, añadir la serie a Mi lista
    fun epMenu(ep: Episode) = MenuTarget(
        epTarget(ep).title, ep.image ?: item.image, "Episodio", favItem = item, rate = epTarget(ep),
    )

    fun playEpisode(ep: Episode, start: Long) {
        nav.push(
            Screen.Player(
                PlayRequest(
                    url = src.episodeUrl(ep),
                    title = "${item.name} · T${ep.season} E${ep.number}",
                    key = "EP:${ep.id}",
                    image = ep.image ?: item.image,
                    isLive = false,
                    startMs = start,
                    parent = item.key,
                    episodes = queue,
                    episodeIndex = queue.indexOfFirst { it.id == ep.id },
                    seriesName = item.name,
                )
            )
        )
    }

    fun playMain() {
        val l = last
        when {
            l != null -> {
                val idx = queue.indexOfFirst { "EP:${it.id}" == l.key }
                nav.push(
                    Screen.Player(
                        PlayRequest(url = l.url, title = l.title, key = l.key, image = l.image, isLive = false, startMs = l.position,
                            parent = item.key, episodes = queue, episodeIndex = idx, seriesName = item.name)
                    )
                )
            }
            first != null -> playEpisode(first, 0)
        }
    }

    if (d.compact) {
        val expanded = true
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            PhoneHeader(item, sd?.details, extra = if (seasons.isNotEmpty()) "${seasons.size} temporada" + (if (seasons.size > 1) "s" else "") else "Serie")
            PhoneActions(
                fav = fav,
                onFav = { prefs.toggleFavorite(item) },
                onPlay = { playMain() },
                onInfo = {},
                playHint = when {
                    last != null -> "Continuar · " + last.title.substringAfterLast("· ")
                    first != null -> "Empezar · T${first.season} E${first.number}"
                    else -> null
                },
                onTrailer = trailer,
            )
            Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
                if (prefs.ratingsEnabled) MyRatingLine(item.key, { rate(item.rateTarget()) })
            }
            PhonePlot(sd?.details, item, expanded, crew)
            when {
                sd == null && !failed -> Text("Cargando episodios…", color = Col.Sub, modifier = Modifier.padding(horizontal = 20.dp))
                seasons.isEmpty() -> Text("No hay episodios disponibles", color = Col.Sub, modifier = Modifier.padding(horizontal = 20.dp))
                else -> {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        seasons.forEach { s ->
                            val sel = s == season
                            Column(
                                Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { season = s },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("Temporada $s", color = if (sel) Col.Text else Col.Sub, fontSize = 16.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium)
                                Box(
                                    Modifier.padding(top = 5.dp).width(if (sel) 28.dp else 0.dp).height(3.dp)
                                        .clip(RoundedCornerShape(50)).background(Col.Text)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    episodes.forEach { ep ->
                        val p = progressMap["EP:${ep.id}"]
                        EpisodeRow(ep, item.name, item.image, p, onLongClick = { menu(epMenu(ep)) }) { playEpisode(ep, p?.position ?: 0L) }
                    }
                }
            }
        }
        return
    }

    Box(Modifier.fillMaxSize().onFocusChanged { hasFocus = it.hasFocus }) {
        TvBackdrop(item, sd?.details)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 36.dp, bottom = 24.dp)) {
            Column(Modifier.fillMaxWidth(0.88f).padding(start = d.edge + 8.dp, end = 24.dp)) {
                Column(Modifier.fillMaxWidth(0.62f)) { TvInfo(item, sd?.details) }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    when {
                        last != null -> ActionButton("▶  Continuar  ·  ${last.title.substringAfterLast("· ")}", primary = true,
                            key = "s-play", focusRequester = playFr) { playMain() }
                        first != null -> ActionButton("▶  Ver T${first.season} E${first.number}", primary = true,
                            key = "s-play", focusRequester = playFr) { playMain() }
                    }
                    ActionButton(if (fav) "✓  En mi lista" else "+  Mi lista", key = "s-fav",
                        focusRequester = if (last == null && first == null) playFr else null) { prefs.toggleFavorite(item) }
                    val mineS = remember(changes) { prefs.rating(item.key) }
                    if (prefs.ratingsEnabled) ActionButton(mineS?.let { "Tu nota ${fmtStars(it.stars)} ★" } ?: "Valorar", key = "s-rate") { rate(item.rateTarget()) }
                    ActionButton("Tráiler", key = "s-trailer") { trailer() }
                    crew?.let { ActionButton("Reparto", key = "s-crew") { it() } }
                }
            }
            Spacer(Modifier.height(14.dp))
            when {
                sd == null && !failed -> Text("Cargando episodios…", color = Col.Sub, modifier = Modifier.padding(start = d.edge + 8.dp))
                seasons.isEmpty() -> Text("No hay episodios disponibles", color = Col.Sub, modifier = Modifier.padding(start = d.edge + 8.dp))
                else -> {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = d.edge + 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(seasons, key = { it }) { s ->
                            SeasonChip("Temporada $s", selected = s == season, memKey = "season/$s") { season = s }
                        }
                    }
                    val epState = rememberLazyListState()
                    // La fila empieza en el capítulo por el que vas
                    LaunchedEffect(season, episodes.size) {
                        val at = episodes.indexOfFirst { "EP:${it.id}" == last?.key }
                        if (!mem.restore) runCatching { epState.scrollToItem(at.coerceAtLeast(0)) }
                    }
                    LazyRow(
                        state = epState,
                        contentPadding = PaddingValues(horizontal = d.edge + 8.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(episodes, key = { i, it -> "$i:${it.id}" }) { _, ep ->
                            val p = progressMap["EP:${ep.id}"]
                            WideCard(
                                title = "${ep.number}. ${cleanTitle(ep.title, item.name)}",
                                image = ep.image ?: item.image,
                                progress = p?.fraction,
                                memKey = "ep/${ep.id}",
                                onLongClick = { menu(epMenu(ep)) },
                            ) { playEpisode(ep, p?.position ?: 0L) }
                        }
                    }
                }
            }
        }
    }
}


/** Abre la lista de nombres de la ficha para ver qué más tienes de cada uno, o null si no se sabe ninguno. */
@Composable
private fun rememberCrew(item: Item, details: Details?): (() -> Unit)? {
    val nav = LocalNav.current
    val menu = LocalItemMenu.current
    fun names(s: String?) = s.orEmpty().split(',', ';').map { it.trim() }.filter { it.length > 2 }
    // Lo que diga el proveedor; si no trae reparto, el de TMDB
    val list by produceState(emptyList<Pair<String, String>>(), item.key, details) {
        val d = details ?: return@produceState
        var directors = names(d.director); var cast = names(d.cast)
        if (cast.isEmpty()) runCatching {
            val id = d.tmdbId?.takeIf { it.isNotBlank() && it != "0" } ?: com.noirplus.tv.data.Tmdb.idOf(item)
            id?.let { com.noirplus.tv.data.Tmdb.upExtra(if (item.kind == com.noirplus.tv.data.Kind.SERIES) "tv" else "movie", it) }?.let { x -> cast = x.cast; if (directors.isEmpty()) directors = names(x.director) }
        }
        value = (directors.take(2).map { it to "Dirección" } + cast.take(10).map { it to "" }).distinctBy { it.first }
    }
    if (list.isEmpty()) return null
    return {
        menu(MenuTarget(com.noirplus.tv.data.Tmdb.clean(item.name).first, item.image, CREW_LABEL, favItem = null, rate = null,
            actions = list.map { (n, job) -> (if (job.isEmpty()) n else "$n  ·  $job") to { nav.push(Screen.Person(null, n)) } }))
    }
}

/**
 * Abre el tráiler en español en YouTube. Si TMDB no tiene uno en español, busca en YouTube
 * "<título> tráiler español".
 */
@Composable
private fun rememberTrailer(item: Item, tmdbId: () -> String?): () -> Unit {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    return {
        if (!busy) {
            busy = true
            scope.launch {
                val url = runCatching { com.noirplus.tv.data.Tmdb.trailer(item, tmdbId()) }.getOrNull()
                openTrailer(ctx, url, com.noirplus.tv.data.Tmdb.clean(item.name).first)
                busy = false
            }
        }
    }
}

// Paquetes conocidos para abrir tráilers. SmartTube, NewPipe y sus variantes no tienen anuncios.
private val SMARTTUBE = listOf("com.teamsmart.videomanager.tv", "com.liskovsoft.smarttubetv.beta", "com.liskovsoft.smarttubetv")
private val NEWPIPE = listOf("org.schabi.newpipe", "org.schabi.newpipelegacy", "org.polymorphicshade.tubular", "org.polymorphicshade.newpipe", "com.github.libretube")
private val YOUTUBE = listOf("com.google.android.youtube.tv", "com.google.android.youtube")
// Palabras clave para reconocer también variantes/forks cuyo nombre de paquete no esté en la lista.
private val SMARTTUBE_KW = listOf("smarttube", "videomanager")
private val NEWPIPE_KW = listOf("newpipe", "tubular", "libretube", "skytube")

internal fun openTrailer(ctx: android.content.Context, url: String?, title: String) {
    ResumePoint.save()
    val pm = ctx.packageManager
    val pref = com.noirplus.tv.data.Prefs(ctx).trailerApp
    fun start(i: android.content.Intent): Boolean = runCatching {
        ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); true
    }.getOrDefault(false)

    // Detecta la app elegida con un enlace de VÍDEO de YouTube (NewPipe se registra para vídeos,
    // no para búsquedas), y así reconoce NewPipe aunque sea una variante/fork.
    val probe = android.content.Intent(android.content.Intent.ACTION_VIEW,
        android.net.Uri.parse(url ?: "https://www.youtube.com/watch?v=aaaaaaaaaaa"))
    val handlers = runCatching { pm.queryIntentActivities(probe, 0) }.getOrDefault(emptyList()).mapNotNull { it.activityInfo }
    fun pick(pkgs: List<String>, kw: List<String> = emptyList()) =
        pkgs.firstNotNullOfOrNull { p -> handlers.firstOrNull { it.packageName == p } }
            ?: handlers.firstOrNull { ai -> kw.any { ai.packageName.contains(it, ignoreCase = true) } }
    val smartTube = pick(SMARTTUBE, SMARTTUBE_KW)
    val newPipe = pick(NEWPIPE, NEWPIPE_KW)
    val chosen = when (pref) {
        "smarttube" -> smartTube ?: newPipe
        "newpipe"   -> newPipe ?: smartTube
        "youtube"   -> pick(YOUTUBE)
        else        -> smartTube ?: newPipe   // auto: cualquier app sin anuncios instalada
    } ?: if (pref != "youtube") (smartTube ?: newPipe) else null

    // Fuerza el VÍDEO en la app elegida (NewPipe abre vídeos directos perfectamente).
    fun openVideo(target: String): Boolean {
        val uri = android.net.Uri.parse(target)
        if (chosen != null && start(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
                .setClassName(chosen.packageName, chosen.name))) return true
        return start(android.content.Intent(android.content.Intent.ACTION_VIEW, uri))
    }

    // 1) El vídeo directo (lo normal). 2) Solo si la peli no tiene NINGÚN vídeo en TMDB, una búsqueda.
    if (url != null && openVideo(url)) return
    // La búsqueda no se fuerza en NewPipe: no sabe abrir enlaces de búsqueda (daría "no se pudo analizar").
    // Se abre con la app que el sistema use para buscar (YouTube/navegador). Caso poco frecuente.
    val q = java.net.URLEncoder.encode("$title tráiler", "UTF-8")
    if (start(android.content.Intent(android.content.Intent.ACTION_VIEW,
            android.net.Uri.parse("https://www.youtube.com/results?search_query=$q")))) return
    android.widget.Toast.makeText(ctx, "No se pudo abrir el tráiler", android.widget.Toast.LENGTH_SHORT).show()
}
