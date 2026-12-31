@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.noirplus.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.desktop.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ───────────────────────── Inicio de sesión ─────────────────────────

/** Código de acceso: en el código solo hay una huella (PBKDF2), nunca el código. */
object AccessCode {
    private const val SALT = "yopWWOxpGgIFO9Fz8ZTz6Q=="
    private const val HASH = "Jtq5inXHOfLhxODB32EF/X07uDPMP1FcFWRy0aS5u0U="
    fun check(input: String): Boolean = runCatching {
        val norm = input.uppercase().filter { it.isLetterOrDigit() }
        val spec = javax.crypto.spec.PBEKeySpec(norm.toCharArray(), java.util.Base64.getDecoder().decode(SALT), 60_000, 256)
        val got = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        java.security.MessageDigest.isEqual(got, java.util.Base64.getDecoder().decode(HASH))
    }.getOrDefault(false)
}

/** App privada: la primera vez en este PC se pide el código de acceso. */
@Composable
fun AccessGate(onOk: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    fun go() { if (AccessCode.check(code)) onOk() else error = "Código incorrecto" }
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF1C1C20), Col.Bg), radius = 1400f)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(420.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Logo(46)
            Text("Introduce el código de acceso", color = Col.Text, fontSize = 17.sp, modifier = Modifier.padding(top = 18.dp))
            Text("Noir+ es una app privada. Solo se pide la primera vez en este PC.", color = Col.Sub, fontSize = 13.sp,
                modifier = Modifier.padding(top = 6.dp, bottom = 20.dp))
            Field("Código", code, onDone = { go() }) { code = it; error = null }
            error?.let { Text(it, color = Col.Error, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            Spacer(Modifier.height(16.dp))
            NButton("Entrar", primary = true, modifier = Modifier.fillMaxWidth()) { go() }
        }
    }
}

@Composable
fun SetupScreen() {
    var accessOk by remember { mutableStateOf(Store.accessOk) }
    if (!accessOk) {
        AccessGate { Store.accessOk = true; accessOk = true }
        return
    }
    var xtream by remember { mutableStateOf(true) }
    var name by remember { mutableStateOf(Store.name) }
    var server by remember { mutableStateOf(Store.server) }
    var user by remember { mutableStateOf(Store.user) }
    var pass by remember { mutableStateOf("") }
    var m3u by remember { mutableStateOf(Store.m3u) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun connect() {
        error = null
        busy = true
        scope.launch {
            try {
                if (name.isNotBlank()) Store.name = name
                val auto = if (!xtream) xtreamFromM3u(m3u) else null
                when {
                    xtream -> { val ok = xtreamLoginAuto(server, user.trim(), pass.trim()); Store.saveXtream(ok, user.trim(), pass.trim()) }
                    auto != null -> { val ok = xtreamLoginAuto(auto.first, auto.second, auto.third); Store.saveXtream(ok, auto.second, auto.third) }
                    else -> { M3uSource(m3u.trim()).all(Kind.LIVE); Store.saveM3u(m3u.trim()) }
                }
                Repo.rebuild()
            } catch (t: Throwable) {
                error = friendlyError(t)
            } finally {
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF1C1C20), Col.Bg), radius = 1400f)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(440.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Logo(46)
            Text("Conecta tu lista para empezar", color = Col.Sub, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp, bottom = 28.dp))
            Row(Modifier.clip(RoundedCornerShape(50)).background(Col.Surface).padding(4.dp)) {
                listOf(true to "Xtream Codes", false to "Enlace M3U").forEach { (v, l) ->
                    Text(l, color = if (xtream == v) Color.Black else Col.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (xtream == v) Color.White else Color.Transparent)
                            .clickable { xtream = v }.pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 20.dp, vertical = 9.dp))
                }
            }
            Spacer(Modifier.height(22.dp))
            Field("Tu nombre (para el saludo)", name) { name = it }
            if (xtream) {
                Field("Servidor (http://dirección:puerto)", server) { server = it }
                Field("Usuario", user) { user = it }
                Field("Contraseña", pass, password = true, onDone = { connect() }) { pass = it }
            } else {
                Field("Enlace de la lista M3U", m3u, onDone = { connect() }) { m3u = it }
            }
            error?.let { Text(it, color = Col.Error, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            Spacer(Modifier.height(18.dp))
            if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(30.dp))
            else NButton("Entrar", primary = true, modifier = Modifier.fillMaxWidth()) { connect() }
            Text("Los datos se guardan solo en este PC.", color = Col.Sub.copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp))
        }
    }
}

@Composable
fun Field(label: String, value: String, password: Boolean = false, onDone: (() -> Unit)? = null, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, label = { Text(label) },
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone?.invoke() }, onGo = { onDone?.invoke() }),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = if (onDone != null) androidx.compose.ui.text.input.ImeAction.Go else androidx.compose.ui.text.input.ImeAction.Next),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Color.White, unfocusedBorderColor = Col.Line, focusedLabelColor = Color.White,
            unfocusedLabelColor = Col.Sub, cursorColor = Color.White, focusedTextColor = Col.Text, unfocusedTextColor = Col.Text,
        ),
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
    )
}

// ───────────────────────── Inicio ─────────────────────────

@Composable
fun HomeScreen() {
    val nav = LocalNav.current
    val changes = Store.changes.intValue
    val dv = Repo.dataVersion.intValue
    val history = remember(changes) { Store.history() }
    // La portada enseña lo que más se está viendo ahora (tiene buenas imágenes); si no se sabe, lo último añadido
    val featured by produceState(emptyList<Item>(), dv) {
        val top = kotlinx.coroutines.withTimeoutOrNull(6000) {
            runCatching {
                val m = Library.items(Kind.MOVIE, Library.TREND).take(5); val sr = Library.items(Kind.SERIES, Library.TREND).take(5)
                (0 until 5).flatMap { listOfNotNull(sr.getOrNull(it), m.getOrNull(it)) }
            }.getOrNull()
        }
        value = if (top != null && top.size >= 4) top.take(8) else {
            val m = Repo.recent(Kind.MOVIE, 5); val sr = Repo.recent(Kind.SERIES, 5)
            (0 until 5).flatMap { listOfNotNull(m.getOrNull(it), sr.getOrNull(it)) }.take(8)
        }
        if (Startup.listsAt == 0L) Startup.listsAt = System.currentTimeMillis()
    }
    CineHome(featured) {
        if (history.isNotEmpty()) item(key = "h") { ContinueRow(history) }
        // Recomendados para ti: solo si hay de dónde sacar gusto; las filas vacías no se muestran
        if (Store.favorites().isNotEmpty() || history.isNotEmpty() || Store.watched().isNotEmpty()) {
            item(key = "rm") {
                val rec by produceState(emptyList<Item>(), changes, dv) { value = runCatching { Library.items(Kind.MOVIE, Library.RECO) }.getOrDefault(emptyList()) }
                if (rec.isNotEmpty()) { SectionTitle("Películas recomendadas para ti") { nav.tab(Screen.Movies) }; ScrollRow(rec, { it.key }) { PosterCard(it) { nav.push(Screen.Detail(it)) } } }
            }
            item(key = "rs") {
                val rec by produceState(emptyList<Item>(), changes, dv) { value = runCatching { Library.items(Kind.SERIES, Library.RECO) }.getOrDefault(emptyList()) }
                if (rec.isNotEmpty()) { SectionTitle("Series recomendadas para ti") { nav.tab(Screen.Series) }; ScrollRow(rec, { it.key }) { PosterCard(it) { nav.push(Screen.Detail(it)) } } }
            }
        }
        item(key = "because") {
            val last = remember(changes) { Store.watched().firstOrNull() }
            val seed by produceState<Item?>(null, last, dv, Store.profileId) { value = runCatching { People.because() }.getOrNull() }
            seed?.let { b -> CategoryRow(b.kind, Category(Library.BECAUSE + b.key, "Porque viste ${Tmdb.clean(b.name).first}")) }
        }
        // Las mismas filas que en la tele. «Mi lista» está en «Mi Noir+». Las vacías no se muestran.
        items(HOME_ROWS, key = { (k, c) -> "hr:$k:${c.id}" }) { (k, c) -> CategoryRow(k, c) }
    }
}

private val HOME_ROWS: List<Pair<Kind, Category>> = listOf(
    Kind.MOVIE to Category(Library.TREND, "Películas en tendencia"),
    Kind.SERIES to Category(Library.NEW + "0-14", "Series con capítulos nuevos"),
    Kind.MOVIE to Category(Library.NEW + "0-14", "Películas recién llegadas"),
    Kind.SERIES to Category(Library.TREND, "Series en tendencia"),
    Kind.SERIES to Category(Library.PLAT + "Netflix", "Series de Netflix"),
    Kind.MOVIE to Category(Library.PLAT + "Netflix", "Películas de Netflix"),
    Kind.SERIES to Category(Library.PLAT + "Max", "Series de Max"),
    Kind.MOVIE to Category(Library.PLAT + "Prime Video", "Películas de Prime Video"),
    Kind.SERIES to Category(Library.PLAT + "Prime Video", "Series de Prime Video"),
    Kind.MOVIE to Category(Library.PLAT + "Disney+", "Películas de Disney+"),
    Kind.SERIES to Category(Library.PLAT + "Apple TV+", "Series de Apple TV+"),
    Kind.SERIES to Category(Library.PLAT + "Movistar Plus+", "Series de Movistar Plus+"),
    Kind.MOVIE to Category(Library.PLAT + "Movistar Plus+", "Películas de Movistar Plus+"),
    Kind.MOVIE to Category(Library.PLAT + "SkyShowtime", "Películas de SkyShowtime"),
    Kind.MOVIE to Category(Library.PLAT + "Filmin", "Películas de Filmin"),
)

/** Tiene ficha (película o serie de tu lista; tus propios vídeos no). */
fun hasFicha(p: com.noirplus.desktop.data.Progress) = (p.parent ?: p.key).let { it.startsWith("MOVIE:") || it.startsWith("SERIES:") }

/** La ficha de algo de «Continuar viendo»: la película, o la serie del capítulo. */
suspend fun fichaOf(p: com.noirplus.desktop.data.Progress): Item? {
    if (!hasFicha(p)) return null
    val k = p.parent ?: p.key
    val kind = if (k.startsWith("SERIES:")) Kind.SERIES else Kind.MOVIE
    // Si ya no está en la lista, al menos se abre con lo que se guardó
    return runCatching { Repo.source?.all(kind)?.firstOrNull { it.key == k } }.getOrNull()
        ?: Item(id = k.substringAfter(':'), name = p.title.substringBefore(" · T"), image = p.image, kind = kind)
}

/** «Continuar viendo» (Inicio y Mi Noir+). Clic derecho: ficha, volver a empezar o quitar. */
@Composable
fun ContinueRow(history: List<Progress>) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    Column {
        SectionTitle("Continuar viendo")
        Text("Clic derecho en uno para ir a su ficha, volver a empezar o quitarlo.", color = Col.Sub, fontSize = 12.sp, modifier = Modifier.padding(start = 40.dp, bottom = 6.dp))
        ScrollRow(history, { it.key }) { p ->
            fun play(at: Long) = nav.push(Screen.Player(PlayRequest(url = p.url, title = p.title, key = p.key, image = p.image, isLive = false,
                startMs = at, parent = p.parent)))
            androidx.compose.foundation.ContextMenuArea(items = {
                listOfNotNull(
                    if (hasFicha(p)) androidx.compose.foundation.ContextMenuItem("Ir a la ficha") { scope.launch { fichaOf(p)?.let { nav.push(Screen.Detail(it)) } } } else null,
                    androidx.compose.foundation.ContextMenuItem("Volver a empezar") { Store.removeProgress(p.key); play(0) },
                    androidx.compose.foundation.ContextMenuItem("Quitar de Continuar viendo") { Store.removeProgress(p.key) },
                )
            }) { WideCard(p.title, p.image, p.fraction) { play(p.position) } }
        }
    }
}

// ───────────────────────── Películas / Series ─────────────────────────

@Composable
fun BrowseScreen(kind: Kind) {
    val src = Repo.source ?: return Message("No hay ninguna lista configurada")
    val dv = Repo.dataVersion.intValue
    var error by remember { mutableStateOf<String?>(null) }
    val cats by produceState<List<Category>?>(null, kind, dv) {
        value = try { src.categories(kind).newestFirst() } catch (t: Throwable) { error = friendlyError(t); emptyList() }
    }
    val nav = LocalNav.current
    var mode by remember(kind) { mutableStateOf(ScreenMemo.modes[kind] ?: "plat") }
    val c = cats
    when {
        c == null -> Loading()
        c.isEmpty() -> Message(error?.let { "No se pudo cargar: $it" } ?: "No hay contenido")
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 20.dp, bottom = 40.dp)) {
            item(key = "title") {
                Row(Modifier.fillMaxWidth().padding(start = 40.dp, end = 40.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (kind == Kind.MOVIE) "Películas" else "Series", color = Col.Text, fontSize = 34.sp, fontFamily = InterDisplay,
                        fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    NButton(if (kind == Kind.MOVIE) "Todas las películas" else "Todas las series") {
                        nav.push(Screen.Category(kind, Category(ALL_ID, if (kind == Kind.MOVIE) "Todas las películas" else "Todas las series")))
                    }
                }
            }
            item(key = "modes") {
                Row(Modifier.padding(start = 40.dp, top = 4.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("plat" to "Plataformas", "genre" to "Géneros", "new" to "Recién subido").forEach { (k, l) ->
                        Chip(l, mode == k) { mode = k; ScreenMemo.modes[kind] = k }
                    }
                }
            }
            when (mode) {
                "plat" -> {
                    items(Tmdb.platforms, key = { "p:$it" }) { g -> CategoryRow(kind, Category(Library.PLAT + g, g)) }
                    item(key = "noplat") { CategoryRow(kind, Category(Library.NO_PLAT, if (kind == Kind.MOVIE) "Cine y otras" else "Otras series")) }
                }
                "genre" -> items(Tmdb.genreNames(kind).entries.toList(), key = { "g:${it.key}" }) { g ->
                    CategoryRow(kind, Category(Library.GENRE + g.key, g.value))
                }
                "new" -> items(listOf("0-1" to "Últimas 24 horas", "1-7" to "Esta semana", "7-30" to "Este mes", "30-90" to "Últimos 3 meses"),
                    key = { "n:${it.first}" }) { (r, l) -> CategoryRow(kind, Category(Library.NEW + r, l)) }
                else -> items(c, key = { it.id }) { cat -> CategoryRow(kind, cat) }
            }
        }
    }
}

const val ALL_ID = "__all"

/** Lo que estabas mirando, para encontrarlo igual al volver de una ficha. Se olvida al pulsar el menú de la izquierda. */
object ScreenMemo {
    val modes = mutableMapOf<Kind, String>()
    var query = ""
    var tab: Kind? = null
    fun clear() { modes.clear(); query = ""; tab = null }
}

@Composable
fun CategoryRow(kind: Kind, cat: Category) {
    val src = Repo.source ?: return
    val nav = LocalNav.current
    val dv = Repo.dataVersion.intValue
    // Si ya estaba calculada sale al momento; si no, se calcula sin parar la pantalla
    val items by produceState(remember(cat.id) { Library.peek(kind, cat.id) }, cat.id, dv, Store.rowSort) {
        value = try { Library.items(kind, cat.id) } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (t: Throwable) { emptyList() }
    }
    val l = items
    if (l != null && l.isEmpty()) return
    val pretty = remember(cat.name) { if (Library.isVirtual(cat.id)) PrettyName(cat.name, null) else prettyCategory(cat.name, kind) }
    Column {
        val logo by produceState<String?>(null, cat.id) {
            if (cat.id.startsWith(Library.PLAT)) value = Tmdb.logo(cat.id.removePrefix(Library.PLAT))
        }
        SectionTitle(pretty.main + (pretty.year?.let { " ($it)" } ?: ""), logo = logo) { nav.push(Screen.Category(kind, cat)) }
        if (l == null) Box(Modifier.fillMaxWidth().height(290.dp))
        else CompositionLocalProvider(LocalNoBadge provides (cat.id.startsWith(Library.REL + "new") || (kind == Kind.MOVIE && cat.id.startsWith(Library.REL)))) {
            ScrollRow(l.take(20), { it.key }) { PosterCard(it) { nav.push(Screen.Detail(it)) } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryScreen(kind: Kind, cat: Category) {
    val src = Repo.source ?: return Message("No hay ninguna lista configurada")
    val nav = LocalNav.current
    val dv = Repo.dataVersion.intValue
    val items by produceState<List<Item>?>(null, cat.id, dv) {
        value = runCatching { Library.items(kind, if (cat.id == ALL_ID) Library.ALL else cat.id) }.getOrDefault(emptyList())
    }
    var query by remember { mutableStateOf("") }
    // 0 fecha de estreno, 2 mejor valoradas, 3 subido por el proveedor. De partida, lo elegido en Ajustes
    var sort by remember { mutableStateOf(if (cat.id.startsWith(Library.NEW)) 3 else when (Store.rowSort) { "rating" -> 2; "added" -> 3; else -> 0 }) }
    // Filtros: varias plataformas y varios géneros a la vez (p. ej. Netflix + Max)
    val canPlat = kind != Kind.LIVE && !Library.isPlatform(cat.id)
    val canGenre = kind != Kind.LIVE && !cat.id.startsWith(Library.GENRE)
    var plats by remember { mutableStateOf(setOf<String>()) }
    var genres by remember { mutableStateOf(setOf<Int>()) }
    val catV = Tmdb.version.intValue
    LaunchedEffect(plats, genres) {
        if (genres.isNotEmpty()) runCatching { Tmdb.allCatalogs(kind) }
        else for (p in plats) runCatching { Tmdb.catalog(kind, p) }
    }
    // Se filtra y ordena aparte, para que escribir no se atasque con listas de miles de títulos
    val shown by produceState<List<Item>?>(null, items, query, sort, plats, genres, if (plats.isEmpty() && genres.isEmpty()) 0 else catV) {
        val base = items ?: return@produceState
        if (query.isNotBlank()) delay(150)
        val q = normText(query.trim())
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            base.filter { q.isEmpty() || normText(it.name).contains(q) }
                .filter { plats.isEmpty() || Tmdb.platformsOf(it).any { p -> p in plats } }
                .filter { genres.isEmpty() || Tmdb.genresOf(it)?.any { g -> g in genres } == true }
                .let { l ->
                    when {
                        // Casi todas las listas llegan ya por estreno: se reordena «Recién subido» o si en Ajustes hay otro orden
                        sort == 0 && (cat.id.startsWith(Library.NEW) || (Store.rowSort != "release" && Library.sortable(cat.id))) -> Tmdb.byRelease(l)
                        sort == 3 -> l.sortedByDescending { it.added }
                        sort == 2 -> l.sortedByDescending { Imdb.cached(it)?.rating ?: 0f }
                        else -> l
                    }
                }
        }
    }
    val title = remember(cat.name) { if (cat.id == ALL_ID || Library.isVirtual(cat.id)) cat.name else prettyCategory(cat.name, kind).let { it.main + (it.year?.let { y -> " ($y)" } ?: "") } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 40.dp, end = 40.dp, top = 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = Col.Text, fontSize = 30.sp, modifier = Modifier.clickable { nav.pop() }.pointerHoverIcon(PointerIcon.Hand).padding(end = 14.dp))
            Text(title, color = Col.Text, fontSize = 28.sp, fontFamily = InterDisplay, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            SearchBox(query, "Buscar aquí", Modifier.width(280.dp)) { query = it }
            Spacer(Modifier.width(12.dp))
            listOf(0 to "Fecha de estreno", 2 to "Mejor valoradas", 3 to "Subido por el proveedor").forEach { (i, l) ->
                Text(l, color = if (sort == i) Color.Black else Col.Sub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp).clip(RoundedCornerShape(50)).background(if (sort == i) Color.White else Color.Transparent)
                        .clickable { sort = i }.pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
        if (canPlat || canGenre) {
            if (canPlat) FlowRow(Modifier.padding(start = 40.dp, end = 40.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Tmdb.platforms.forEach { p -> PickChip(p, p in plats) { plats = if (p in plats) plats - p else plats + p } }
            }
            if (canGenre) FlowRow(Modifier.padding(start = 40.dp, end = 40.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Tmdb.genreNames(kind).entries.forEach { g ->
                    PickChip(g.value, g.key in genres) { genres = if (g.key in genres) genres - g.key else genres + g.key }
                }
            }
            if (plats.isNotEmpty() || genres.isNotEmpty()) Text(
                listOfNotNull(shown?.let { "${it.size} resultados" },
                    Tmdb.platforms.filter { it in plats }.takeIf { it.isNotEmpty() }?.joinToString(" + "),
                    genres.mapNotNull { Tmdb.genreNames(kind)[it] }.takeIf { it.isNotEmpty() }?.joinToString(" + "),
                    "Quitar filtros").joinToString("   ·   "),
                color = Col.Sub, fontSize = 12.sp,
                modifier = Modifier.padding(start = 40.dp, bottom = 8.dp).clickable { plats = emptySet(); genres = emptySet() }.pointerHoverIcon(PointerIcon.Hand))
        }
        val l = shown
        when {
            l == null -> Loading()
            l.isEmpty() -> Message(if (query.isBlank() && plats.isEmpty() && genres.isEmpty()) "No hay contenido" else "Sin resultados con estos filtros")
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(170.dp),
                contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 8.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                itemsIndexed(l, key = { i, it -> "$i:${it.key}" }) { _, it ->
                    PosterCard(it, width = 170.dp) { if (it.kind == Kind.LIVE) nav.push(Screen.Player(liveRequest(it, l))) else nav.push(Screen.Detail(it)) }
                }
            }
        }
    }
}

@Composable
fun SearchBox(value: String, hint: String, modifier: Modifier = Modifier, autoFocus: Boolean = false, onChange: (String) -> Unit) {
    val fr = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    Row(modifier.height(40.dp).clip(RoundedCornerShape(50)).background(Col.Surface2).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Search, null, tint = Col.Sub, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, color = Col.Sub, fontSize = 14.sp)
            BasicTextField(value, onChange, singleLine = true, textStyle = TextStyle(color = Col.Text, fontSize = 14.sp, fontFamily = Inter),
                cursorBrush = SolidColor(Color.White), modifier = Modifier.fillMaxWidth().focusRequester(fr))
        }
    }
}

fun liveRequest(ch: Item, list: List<Item>, numbers: List<Int> = emptyList()): PlayRequest {
    val src = Repo.source
    return PlayRequest(url = src?.streamUrl(ch) ?: "", title = ch.name, key = ch.key, image = ch.image, isLive = true,
        channels = list, channelIndex = list.indexOfFirst { it.key == ch.key }.coerceAtLeast(0), channelNumbers = numbers)
}

// ───────────────────────── Mi Noir+ ─────────────────────────

/** Lo tuyo en un solo sitio: lo que tienes a medias, tu lista, tus avisos y lo que has visto. */
@Composable
fun MyListScreen() {
    val nav = LocalNav.current
    val changes = Store.changes.intValue
    val history = remember(changes) { Store.history() }
    val favs = remember(changes) { Store.favorites() }
    val programs = remember(changes) { ProgramReminders.all().filter { it.start > System.currentTimeMillis() - 15 * 60_000L } }
    val ups = remember(changes) { Upcoming.reminders().sortedBy { it.date } }
    val seenKeys = remember(changes) { Store.watched() }
    val seen by produceState(emptyList<Item>(), seenKeys, Repo.dataVersion.intValue) {
        val src = Repo.source
        value = if (src == null || seenKeys.isEmpty()) emptyList() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val want = seenKeys.toSet()
            val by = listOf(Kind.MOVIE, Kind.SERIES).flatMap { k -> runCatching { src.all(k) }.getOrDefault(emptyList()).filter { it.key in want } }.associateBy { it.key }
            seenKeys.mapNotNull { by[it] }.take(40)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Text("Mi Noir+", color = Col.Text, fontSize = 34.sp, fontFamily = InterDisplay, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 40.dp, top = 24.dp, bottom = 4.dp))
        if (history.isEmpty() && favs.isEmpty() && programs.isEmpty() && ups.isEmpty() && seenKeys.isEmpty())
            Message("Aquí saldrá lo tuyo: lo que tengas a medias, tu lista, tus avisos y lo que hayas visto.")
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            if (history.isNotEmpty()) item(key = "h") { ContinueRow(history) }
            listOf("Mi lista · Películas" to Kind.MOVIE, "Mi lista · Series" to Kind.SERIES, "Mi lista · Canales" to Kind.LIVE).forEach { (t, k) ->
                val l = favs.filter { it.kind == k }
                if (l.isNotEmpty()) item(key = "f$k") {
                    SectionTitle("$t (${l.size})")
                    ScrollRow(l, { it.key }) { PosterCard(it) { if (k == Kind.LIVE) nav.push(Screen.Player(liveRequest(it, l))) else nav.push(Screen.Detail(it)) } }
                }
            }
            if (programs.isNotEmpty() || ups.isNotEmpty()) item(key = "a") {
                SectionTitle("Mis avisos (${programs.size + ups.size})")
                Text("Clic derecho en uno para quitarlo.", color = Col.Sub, fontSize = 12.sp, modifier = Modifier.padding(start = 40.dp, bottom = 6.dp))
                ScrollRow(programs.map { it as Any } + ups, { a -> if (a is ProgramReminders.Reminder) a.id else Upcoming.remindKey(a as Upcoming.Up) }) { a ->
                    androidx.compose.foundation.ContextMenuArea(items = {
                        listOf(androidx.compose.foundation.ContextMenuItem("Quitar aviso") {
                            if (a is ProgramReminders.Reminder) ProgramReminders.remove(a) else Upcoming.toggleReminder(a as Upcoming.Up)
                        })
                    }) {
                        if (a is ProgramReminders.Reminder) WideCard(programWhen(a.start) + " · " + a.title + " · " + a.channel.name, a.channel.image, 0f) {
                            nav.push(Screen.Player(liveRequest(a.channel, listOf(a.channel))))
                        } else (a as Upcoming.Up).let { up ->
                            WideCard(up.name + " · " + Upcoming.label(up) + (if (up.date > 0) " · ${up.date % 100}/${up.date / 100 % 100}" else ""), up.backdrop ?: up.poster, 0f) { nav.push(Screen.UpInfo(up)) }
                        }
                    }
                }
            }
            if (seen.isNotEmpty()) item(key = "v") {
                SectionTitle("Visto hace poco")
                ScrollRow(seen, { it.key }) { PosterCard(it) { nav.push(Screen.Detail(it)) } }
            }
        }
    }
}

/** «Hoy 22:00», «Mañana 09:30» o «24/12 22:00». */
private fun programWhen(t: Long): String {
    val d = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault())
    val n = java.time.LocalDate.now()
    val word = when (d.toLocalDate()) { n -> "Hoy"; n.plusDays(1) -> "Mañana"; else -> "${d.dayOfMonth}/${d.monthValue}" }
    return word + String.format(" %02d:%02d", d.hour, d.minute)
}

// ───────────────────────── Mi contenido ─────────────────────────

@Composable
fun MyContentScreen() {
    val nav = LocalNav.current
    val changes = Store.changes.intValue
    val mcUrl = Store.myContentUrl
    val groups by produceState<List<Pair<String, List<Item>>>?>(null, mcUrl, changes) {
        value = if (mcUrl.isBlank()) emptyList() else runCatching { MyContent.groups(mcUrl) }.getOrDefault(emptyList())
    }
    Column(Modifier.fillMaxSize()) {
        Text("Mi contenido", color = Col.Text, fontSize = 34.sp, fontFamily = InterDisplay, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 40.dp, top = 24.dp, bottom = 12.dp))
        val g = groups
        when {
            !Store.profile.myContent -> Message("Este perfil no tiene activado «Mi contenido».")
            mcUrl.isBlank() -> Message("Configura el enlace de tus vídeos en Ajustes → Mi contenido.")
            g == null -> Loading()
            g.isEmpty() -> Message("No hay nada todavía, o no se pudo leer el enlace de tus vídeos.")
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp)) {
                g.forEach { (name, items) ->
                    item(key = name) {
                        SectionTitle(name)
                        ScrollRow(items, { it.key }) { itm ->
                            PosterCard(itm) {
                                val p = Store.progress(itm.key)
                                itm.url?.let { u ->
                                    nav.push(Screen.Player(PlayRequest(url = u, title = itm.name, key = itm.key,
                                        image = itm.image, isLive = false, startMs = p?.position ?: 0L)))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ───────────────────────── Buscar ─────────────────────────

@Composable
fun SearchScreen() {
    val src = Repo.source ?: return Message("No hay ninguna lista configurada")
    val nav = LocalNav.current
    val dv = Repo.dataVersion.intValue
    var query by remember { mutableStateOf(ScreenMemo.query) }
    // null = todo por filas; si no, solo ese tipo en rejilla
    var tab by remember { mutableStateOf(ScreenMemo.tab) }
    // Los nombres se preparan una vez (sin tildes ni mayúsculas): escribir va fluido aunque haya miles de títulos
    val index by produceState<List<Pair<Item, String>>?>(null, dv) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            listOf(Kind.MOVIE, Kind.SERIES, Kind.LIVE).flatMap { k -> runCatching { src.all(k) }.getOrDefault(emptyList()) }
                .map { it to normText(it.name) }
        }
    }
    val found by produceState<Pair<String, Map<Kind, List<Item>>>?>(null, index, query) {
        val all = index ?: return@produceState
        val q = normText(query.trim())
        if (q.length < 2) { value = null; return@produceState }
        delay(180)
        value = q to kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { searchGroups(all, q) }
    }
    val changes = Store.changes.intValue
    val recents = remember(changes) { Store.recentSearches }
    // Actores y directores con ese nombre
    val people by produceState(emptyList<People.Person>(), query) {
        if (query.trim().length < 3) { value = emptyList(); return@produceState }
        delay(400)
        value = runCatching { People.search(query) }.getOrDefault(emptyList())
    }
    fun setQuery(v: String) { query = v; ScreenMemo.query = v }
    fun setTab(k: Kind?) { tab = k; ScreenMemo.tab = k }
    fun open(it: Item, group: List<Item>) {
        val q = query.trim()
        if (q.length >= 2) Store.recentSearches = listOf(q) + Store.recentSearches.filter { r -> !r.equals(q, true) }
        if (it.kind == Kind.LIVE) nav.push(Screen.Player(liveRequest(it, group))) else nav.push(Screen.Detail(it))
    }
    Column(Modifier.fillMaxSize()) {
        Text("Buscar", color = Col.Text, fontSize = 34.sp, fontFamily = InterDisplay, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 40.dp, top = 24.dp, bottom = 12.dp))
        SearchBox(query, "Películas, series o canales", Modifier.padding(horizontal = 40.dp).width(520.dp), autoFocus = true) { setQuery(it) }
        val r = found
        val short = query.trim().length < 2
        if (people.isNotEmpty() && !short) {
            Text("Actores y directores", color = Col.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 40.dp, top = 18.dp))
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(Modifier.padding(start = 40.dp, top = 10.dp, end = 40.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                people.forEach { p -> PickChip("${p.name}  ·  ${p.job}", false) { nav.push(Screen.Person(p.id, p.name)) } }
            }
        }
        when {
            index == null -> Loading()
            short && recents.isEmpty() -> Message("Escribe al menos 2 letras")
            short -> Column(Modifier.padding(start = 40.dp, top = 24.dp, end = 40.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Búsquedas recientes", color = Col.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("Borrar", color = Col.Sub, fontSize = 13.sp, modifier = Modifier.padding(start = 14.dp).clip(RoundedCornerShape(50))
                        .clickable { Store.recentSearches = emptyList() }.pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 10.dp, vertical = 5.dp))
                }
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    recents.forEach { t -> PickChip(t, false) { setQuery(t) } }
                }
            }
            r == null -> Loading()
            r.second.values.all { it.isEmpty() } && people.isNotEmpty() -> Unit
            r.second.values.all { it.isEmpty() } -> Message("Sin resultados para «${query.trim()}»")
            else -> {
                val groups = r.second
                // Si lo que tenías elegido ya no tiene resultados, se enseña todo
                val cur = tab?.takeIf { groups[it].orEmpty().isNotEmpty() }
                Row(Modifier.padding(start = 40.dp, top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Todo", cur == null) { setTab(null) }
                    SEARCH_GROUPS.forEach { (k, l) ->
                        val n = groups[k].orEmpty().size
                        if (n > 0) Chip("$l · " + if (n >= SEARCH_MAX) "$SEARCH_MAX+" else "$n", cur == k) { setTab(k) }
                    }
                }
                if (cur == null) LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp)) {
                    SEARCH_GROUPS.forEach { (k, l) ->
                        val g = groups[k].orEmpty()
                        if (g.isNotEmpty()) item(key = k.name) {
                            SectionTitle(l) { setTab(k) }
                            key(r.first) { ScrollRow(g.take(20), { it.key }) { PosterCard(it) { open(it, g) } } }
                        }
                    }
                } else {
                    val g = groups[cur].orEmpty()
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(170.dp),
                        contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 20.dp, bottom = 40.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(22.dp),
                    ) { itemsIndexed(g, key = { _, it -> it.key }) { _, it -> PosterCard(it, width = 170.dp) { open(it, g) } } }
                }
            }
        }
    }
}

/** Lo que tienes en tu lista de un actor, una actriz, un director o una directora. */
@Composable
fun PersonScreen(id: String?, name: String) {
    val nav = LocalNav.current
    val dv = Repo.dataVersion.intValue
    val found by produceState<List<Pair<Kind, List<Item>>>?>(null, id, name, dv) {
        val pid = id ?: People.search(name).firstOrNull()?.id
        value = if (pid == null) emptyList() else listOf(Kind.MOVIE, Kind.SERIES).map { k ->
            k to try { Library.items(k, Library.PERSON + pid) } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Throwable) { emptyList() }
        }.filter { it.second.isNotEmpty() }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 40.dp, top = 24.dp, end = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = Col.Text, fontSize = 30.sp, modifier = Modifier.clickable { nav.pop() }.pointerHoverIcon(PointerIcon.Hand).padding(end = 14.dp))
            Text(name, color = Col.Text, fontSize = 30.sp, fontFamily = InterDisplay, fontWeight = FontWeight.Bold)
        }
        val f = found
        when {
            f == null -> Loading()
            f.isEmpty() -> Message("No hay nada de $name en tu lista")
            else -> {
                val n = f.sumOf { it.second.size }
                Text(if (n == 1) "1 título en tu lista" else "$n títulos en tu lista", color = Col.Sub, fontSize = 14.sp, modifier = Modifier.padding(start = 40.dp, top = 6.dp))
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp)) {
                    items(f, key = { it.first.name }) { (k, l) ->
                        SectionTitle(if (k == Kind.MOVIE) "Películas" else "Series")
                        ScrollRow(l, { it.key }) { PosterCard(it) { nav.push(Screen.Detail(it)) } }
                    }
                }
            }
        }
    }
}

private val SEARCH_GROUPS = listOf(Kind.MOVIE to "Películas", Kind.SERIES to "Series", Kind.LIVE to "Canales")
private const val SEARCH_MAX = 200

/** Resultados por tipo: primero los que empiezan por lo escrito, luego los que tienen una palabra que empieza así, y luego el resto. */
private fun searchGroups(all: List<Pair<Item, String>>, q: String): Map<Kind, List<Item>> {
    val out = Kind.entries.associateWith { Array(3) { ArrayList<Item>() } }
    for ((it, name) in all) {
        val at = name.indexOf(q)
        if (at < 0) continue
        // El prefijo de idioma del proveedor («ES| ») no cuenta como principio del título
        val start = if (name.length > 4 && !name[2].isLetterOrDigit() && name[0].isLetter() && name[1].isLetter())
            (2 until name.length).firstOrNull { i -> name[i].isLetterOrDigit() } ?: 0 else 0
        val rank = when {
            at == 0 || name.startsWith(q, start) -> 0
            (" $name").contains(" $q") -> 1
            else -> 2
        }
        out[it.kind]!![rank] += it
    }
    return out.mapValues { (_, r) -> (r[0] + r[1] + r[2]).distinctBy { it.key }.take(SEARCH_MAX) }
}


/** Pastilla de filtro que se marca y desmarca (se pueden elegir varias). */
@Composable
private fun PickChip(label: String, on: Boolean, onClick: () -> Unit) {
    Text((if (on) "✓  " else "") + label, color = if (on) Color.Black else Col.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick).pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 14.dp, vertical = 7.dp))
}
