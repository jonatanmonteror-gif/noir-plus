package com.noirplus.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.tv.data.Category
import com.noirplus.tv.data.Item
import com.noirplus.tv.data.Kind
import com.noirplus.tv.data.Platforms
import com.noirplus.tv.data.Repo
import com.noirplus.tv.data.Tmdb
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Carpeta completa: cuadrícula con buscador dentro de la carpeta y orden. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun CategoryScreen(kind: Kind, cat: Category, startSearch: Boolean = false) {
    val src = Repo.source ?: return Message("No hay ninguna lista configurada")
    val nav = LocalNav.current
    val d = LocalDims.current
    val keyboard = LocalSoftwareKeyboardController.current
    val isAll = cat.id == ALL_ID
    val prefs = Repo.prefs
    val virtual = com.noirplus.tv.data.Library.isVirtual(cat.id)
    var cols by remember { androidx.compose.runtime.mutableIntStateOf(prefs.gridCols) }
    val genreV = if (cat.id.startsWith(com.noirplus.tv.data.Library.GENRE)) Tmdb.genreVersion.intValue else 0
    val items by produceMemo<List<Item>?>("items-$kind-${cat.id}", null, kind, cat.id, Repo.dataVersion.intValue, genreV) {
        runCatching { com.noirplus.tv.data.Library.items(kind, cat.id) }.getOrDefault(emptyList())
    }
    val pretty = remember(cat.name) { if (virtual) PrettyName(cat.name, null) else prettyCategory(cat.name, kind) }
    var searching by rememberSaveable { mutableStateOf(startSearch) }
    var query by rememberSaveable { mutableStateOf("") }
    // El orden de partida se elige en Ajustes; en la tele se cambia también aquí (se mantiene al volver de una ficha)
    val isNew = cat.id.startsWith(com.noirplus.tv.data.Library.NEW)
    var sortRaw by rememberSaveable { mutableStateOf("") }
    val sort = runCatching { SortMode.valueOf(sortRaw) }.getOrNull() ?: if (isNew) SortMode.ADDED else prefs.defaultSort
    // Filtro por plataforma (TMDB): se descarga el catálogo de la plataforma una vez y se cruza con la lista.
    // No aparece dentro de carpetas que ya son de una plataforma ("Series Netflix", "HBO"…).
    val canFilter = kind != Kind.LIVE && Tmdb.configured() &&
        !com.noirplus.tv.data.Library.isPlatformList(cat.id) && (virtual || Platforms.fromFolder(cat.name) == null)
    // Varias plataformas a la vez (p. ej. Netflix + Max): se guardan como "Netflix|Max"
    var platformsRaw by rememberSaveable { mutableStateOf("") }
    val platforms = remember(platformsRaw) { platformsRaw.split('|').filter { it.isNotEmpty() }.toSet() }
    // Al volver atrás, los catálogos ya cargados salen al momento (así no se pierde la posición)
    var catalogs by remember { mutableStateOf<List<Tmdb.Catalog>?>(Memo.get("plat-$kind-$platformsRaw")) }
    var progress by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(platformsRaw) {
        val memoKey = "plat-$kind-$platformsRaw"
        Memo.get<List<Tmdb.Catalog>>(memoKey)?.let { catalogs = it; return@LaunchedEffect }
        catalogs = null
        failed = emptyList()
        if (platforms.isEmpty()) return@LaunchedEffect
        val got = mutableListOf<Tmdb.Catalog>()
        val bad = mutableListOf<String>()
        try {
            for (p in Platforms.main.filter { it in platforms }) {
                progress = "Cargando catálogo de $p…"
                val c = Tmdb.catalog(kind, p) { done, total ->
                    if (total > 1 && (done % 5 == 0 || done == total)) progress = "Cargando catálogo de $p… ${done * 100 / total}%"
                }
                if (c != null) got += c else bad += p
            }
            catalogs = got
            if (bad.isEmpty()) Memo.put("plat-$kind-$platformsRaw", got)
            failed = bad
        } finally {
            progress = null
        }
    }
    // Filtro por género (TMDB), también varios a la vez. No sale dentro de una lista que ya es de un género.
    val canGenre = kind != Kind.LIVE && Tmdb.configured() && !cat.id.startsWith(com.noirplus.tv.data.Library.GENRE)
    var genresRaw by rememberSaveable { mutableStateOf("") }
    val genres = remember(genresRaw) { genresRaw.split(',').mapNotNull { it.toIntOrNull() }.toSet() }
    var genreCats by remember { mutableStateOf<Collection<Tmdb.Catalog>?>(Memo.get("genres-$kind")) }
    val genreV2 = if (genres.isNotEmpty()) Tmdb.genreVersion.intValue else 0
    LaunchedEffect(genres.isNotEmpty()) {
        if (genres.isEmpty()) return@LaunchedEffect
        Tmdb.indexGenres(kind)
        genreCats = Tmdb.allCatalogs(kind).values.also { Memo.put("genres-$kind", it) }
    }
    val fieldFr = remember { FocusRequester() }
    LaunchedEffect(searching) {
        if (searching) {
            delay(150)
            runCatching { fieldFr.requestFocus() }
        }
    }
    // Cargar los catálogos para ordenar por fecha de estreno de TMDB (y reordenar cuando lleguen)
    val catV = Tmdb.catalogsVersion.intValue
    LaunchedEffect(kind) { if (kind != Kind.LIVE && Tmdb.configured()) runCatching { Tmdb.allCatalogs(kind) } }
    // Se filtra y se ordena fuera de la pantalla: con decenas de miles de títulos, la tele se quedaba parada un momento
    val shownSlot = "shown-$kind-${cat.id}"
    val shownKey = "$query|$sort|$platformsRaw|$genresRaw|${Repo.dataVersion.intValue}"
    var shown by remember { mutableStateOf<List<Item>?>(Memo.get<Pair<String, List<Item>>>(shownSlot)?.takeIf { it.first == shownKey }?.second) }
    LaunchedEffect(items, query, sort, platformsRaw, catalogs, genresRaw, genreCats, genreV2, catV) {
        val q = normText(query.trim())
        val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { items?.let { all ->
            var l = if (q.isEmpty()) all else all.filter { normText(it.name).contains(q) }
            if (platforms.isNotEmpty()) l = catalogs?.let { cs -> l.filter { i -> cs.any { it.has(i) } } } ?: emptyList()
            if (genres.isNotEmpty()) l = genreCats?.let { cs -> l.filter { i -> Tmdb.genresOf(i, cs)?.any { it in genres } == true } } ?: emptyList()
            l.sortedFor(sort)
        } }
        shown = res
        if (res != null) Memo.put(shownSlot, shownKey to res)
    }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Tele: al entrar, el mando empieza en la primera carátula (antes, en «Atrás»). Al volver de una ficha sigue donde estabas.
    val firstFr = remember { FocusRequester() }
    val sortFr = remember { FocusRequester() }
    val gridFr = Modifier.focusProperties { exit = { if (it == androidx.compose.ui.focus.FocusDirection.Up) sortFr else FocusRequester.Default } }.focusGroup()
    var entered by rememberSaveable { mutableStateOf(startSearch) }
    val openedAt = remember { android.os.SystemClock.uptimeMillis() }
    LaunchedEffect(shown.isNullOrEmpty()) {
        if (!d.tv || entered || shown.isNullOrEmpty()) return@LaunchedEffect
        entered = true
        for (n in 0 until 12) {
            delay(60)
            if (com.noirplus.tv.KeyClock.last > openedAt) break // ya te has movido tú
            if (runCatching { firstFr.requestFocus() }.isSuccess) break
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (d.compact) {
            // Móvil: el título entero en su línea y debajo el buscador con iconos sencillos (sin círculos)
            Column(Modifier.fillMaxWidth().padding(start = d.edge - 10.dp, end = d.edge - 6.dp, top = 6.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).clickable { nav.pop() },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = Col.Text, modifier = Modifier.size(22.dp)) }
                    Text(
                        buildAnnotatedString {
                            append(pretty.main)
                            pretty.year?.let { withStyle(SpanStyle(fontSize = 14.sp, color = Col.Sub)) { append("  ($it)") } }
                        },
                        fontFamily = InterDisplay, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Col.Text,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 26.sp, modifier = Modifier.weight(1f).padding(start = 2.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(50)).background(Col.Surface2).padding(start = 14.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Search, null, tint = Col.Sub, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) Text("Buscar", color = Col.Sub, fontSize = 14.sp, maxLines = 1)
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = TextStyle(color = Col.Text, fontSize = 14.sp, fontFamily = Inter),
                                cursorBrush = SolidColor(Col.Text),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                                modifier = Modifier.fillMaxWidth().focusRequester(fieldFr),
                            )
                        }
                        if (query.isNotEmpty()) Box(
                            Modifier.size(30.dp).clip(CircleShape).clickable { query = ""; keyboard?.hide() },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Filled.Close, "Borrar", tint = Col.Sub, modifier = Modifier.size(16.dp)) }
                    }
                    androidx.compose.runtime.CompositionLocalProvider(LocalPlainIcons provides true) {
                        if (canGenre) {
                            Spacer(Modifier.width(4.dp))
                            GenreButton(genres, Tmdb.genreNames(kind)) { g -> genresRaw = g.joinToString(",") }
                        }
                        if (canFilter) {
                            Spacer(Modifier.width(2.dp))
                            PlatformButton(platforms, Platforms.main) { p -> platformsRaw = Platforms.main.filter { it in p }.joinToString("|") }
                        }
                        Spacer(Modifier.width(2.dp))
                        ColumnsButton(cols) { cols = it; prefs.gridCols = it }
                    }
                }
            }
        } else Row(
            Modifier.fillMaxWidth().padding(start = d.edge - 4.dp, end = d.edge - 4.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(Col.Glass.copy(alpha = 0.14f)).clickable { nav.pop() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = Col.Text, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(10.dp))
            if (searching) {
                Row(
                    Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(50)).background(Col.Surface2).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Search, null, tint = Col.Sub, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("Buscar en ${cat.name}", color = Col.Sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = Col.Text, fontSize = 14.sp, fontFamily = Inter),
                            cursorBrush = SolidColor(Col.Text),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(fieldFr),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                RoundIconButton(Icons.Filled.Close, "Cerrar búsqueda") {
                    query = ""
                    searching = false
                    keyboard?.hide()
                }
            } else {
                Text(
                    buildAnnotatedString {
                        append(pretty.main)
                        pretty.year?.let { withStyle(SpanStyle(fontSize = 13.sp, color = Col.Sub)) { append("  ($it)") } }
                    },
                    fontFamily = InterDisplay, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = Col.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                RoundIconButton(Icons.Filled.Search, "Buscar") { searching = true }
            }
            if (canGenre && !d.tv) {
                Spacer(Modifier.width(8.dp))
                GenreButton(genres, Tmdb.genreNames(kind)) { g -> genresRaw = g.joinToString(",") }
            }
            if (canFilter && !d.tv) {
                Spacer(Modifier.width(8.dp))
                PlatformButton(platforms, Platforms.main) { p -> platformsRaw = Platforms.main.filter { it in p }.joinToString("|") }
            }
            if (d.compact) {
                Spacer(Modifier.width(8.dp))
                ColumnsButton(cols) { cols = it; prefs.gridCols = it }
            }
        }
        // Tele: el orden, a la vista y de una pulsación
        if (d.tv && kind != Kind.LIVE) SortRow(sort, sortFr, {
            if (canGenre) GenreButton(genres, Tmdb.genreNames(kind), named = true) { g -> genresRaw = g.joinToString(",") }
            if (canFilter) PlatformButton(platforms, Platforms.main, named = true) { p -> platformsRaw = Platforms.main.filter { it in p }.joinToString("|") }
        }, canGenre || canFilter) { m -> sortRaw = m.name; scope.launch { gridState.scrollToItem(0) } }
        if (query.isNotBlank() || platforms.isNotEmpty() || genres.isNotEmpty()) {
            Text(
                listOfNotNull(
                    shown?.let { "${it.size} resultados" },
                    platforms.takeIf { it.isNotEmpty() }?.let { ps -> Platforms.main.filter { it in ps }.joinToString(" + ") },
                    genres.takeIf { it.isNotEmpty() }?.let { gs -> gs.mapNotNull { Tmdb.genreNames(kind)[it] }.joinToString(" + ") },
                    progress,
                    if (genres.isNotEmpty()) Tmdb.genreProgress.value?.let { "clasificando ${it.first}/${it.second}" } else null,
                ).joinToString("  ·  "),
                color = Col.Sub, fontSize = 12.sp, modifier = Modifier.padding(start = d.edge, bottom = 6.dp),
            )
        }
        val list = shown
        when {
            list == null -> Loading()
            list.isEmpty() && progress != null -> Loading()
            list.isEmpty() -> Message(when {
                query.isNotBlank() -> "Sin resultados para «${query.trim()}»"
                platforms.isNotEmpty() && failed.isNotEmpty() -> "No se pudo cargar el catálogo de ${failed.joinToString(", ")}. Revisa la conexión."
                platforms.isNotEmpty() -> "Nada de " + Platforms.main.filter { it in platforms }.joinToString(" ni ") + " aquí"
                else -> "No hay contenido en esta categoría"
            })
            // Tele: subiendo desde las carátulas se llega siempre a «Ordenar por» (antes se saltaba hasta «Atrás»)
            else -> Box(Modifier.fillMaxSize().then(if (d.tv && kind != Kind.LIVE) gridFr else Modifier)) { LazyVerticalGrid(
                columns = if (LocalDims.current.compact) GridCells.Fixed(cols) else GridCells.Adaptive(LocalDims.current.poster),
                modifier = Modifier.fillMaxSize(),
                state = gridState,
                contentPadding = PaddingValues(start = d.edge, end = d.edge, top = 4.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(d.gap),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                itemsIndexed(list, key = { i, it2 -> "$i:${it2.key}" }) { i, item ->
                    PosterCard(item, memKey = "cat/${item.key}", fill = true, focusRequester = if (i == 0) firstFr else null, onFocus = {}) { nav.push(Screen.Detail(item)) }
                }
            } }
        }
    }
}

/** «Ordenar por» en las listas completas de la tele. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SortRow(sort: SortMode, selFr: FocusRequester, filters: @Composable () -> Unit, hasFilters: Boolean, onChange: (SortMode) -> Unit) {
    val d = LocalDims.current
    val opts = listOf(SortMode.RECENT to "Fecha de estreno", SortMode.ADDED to "Subido por el proveedor", SortMode.RATING to "Mejor valoradas")
    // La opción a la que se llega: la elegida (o la primera, si en Ajustes está «Original»)
    val target = opts.firstOrNull { it.first == sort }?.first ?: opts[0].first
    Row(
        Modifier.fillMaxWidth()
            .focusProperties { enter = { selFr } }.focusGroup()
            .padding(start = d.edge, end = d.edge, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Ordenar por", color = Col.Sub, fontSize = 13.sp, modifier = Modifier.padding(end = 4.dp))
        opts.forEach { (m, label) -> ModeChip(label, m == sort, "sort-${m.name}", if (m == target) selFr else null) { onChange(m) } }
        if (hasFilters) {
            Text("Filtrar", color = Col.Sub, fontSize = 13.sp, modifier = Modifier.padding(start = 18.dp, end = 4.dp))
            filters()
        }
    }
}
