package com.noirplus.tv.ui

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.noirplus.tv.data.Details
import com.noirplus.tv.data.Item
import com.noirplus.tv.data.Kind
import com.noirplus.tv.data.Repo
import com.noirplus.tv.data.Tmdb
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Portada «de cine» de la tele: imagen a toda la pantalla, logo del título y filas que suben por encima.
 * Solo se anima movimiento y transparencia (graphicsLayer): no se vuelve a medir nada mientras se mueve.
 */

/** Animaciones: 2 = completas, 1 = suaves (sin zoom ni entradas), 0 = ninguna. */
@Composable
fun animLevel(): Int = Repo.prefs.run { changes.intValue; animLevel }

/** Hueco que deja a la izquierda el menú recogido de la tele (0 fuera de la pantalla principal). */
val LocalRail = staticCompositionLocalOf { 0.dp }

/** Se dibuja también por debajo del menú lateral, hasta el borde de la pantalla. */
private fun Modifier.bleedStart(w: Dp) = layout { m, c ->
    val extra = w.roundToPx()
    val p = m.measure(c.copy(minWidth = c.maxWidth + extra, maxWidth = c.maxWidth + extra))
    layout(c.maxWidth, p.height) { p.place(-extra, 0) }
}

/**
 * Descarga la imagen y solo la devuelve cuando está lista: el fundido va siempre de una foto a otra,
 * nunca a un hueco negro. Mientras tanto se sigue viendo la anterior.
 */
@Composable
private fun rememberPhoto(url: String?): ImageBitmap? {
    val ctx = LocalContext.current
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        if (url == null) return@LaunchedEffect
        img = loadPhoto(ctx, url) ?: img
    }
    return img
}

private fun photoRequest(ctx: android.content.Context, url: String) =
    ImageRequest.Builder(ctx).data(url).size(1280, 720).allowRgb565(false).build()

private suspend fun loadPhoto(ctx: android.content.Context, url: String): ImageBitmap? =
    ((ctx.imageLoader.execute(photoRequest(ctx, url)) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap?.asImageBitmap()

/** Imagen de fondo con fundido y, con las animaciones completas, un acercamiento muy lento. */
@Composable
fun CinePhoto(url: String?, zoom: Boolean, modifier: Modifier = Modifier) {
    val level = animLevel()
    val img = rememberPhoto(url)
    Crossfade(img, modifier, animationSpec = tween(when (level) { 0 -> 0; 1 -> 350; else -> 700 }), label = "cine") { b ->
        val z = remember { Animatable(1f) }
        LaunchedEffect(zoom, level) { if (zoom && level >= 2 && b != null) z.animateTo(1.07f, tween(14_000, easing = LinearEasing)) }
        if (b != null) Image(b, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = z.value; scaleY = z.value })
    }
}

/** Degradados sobre la imagen: a la izquierda (texto y menú) y abajo (filas). */
@Composable
fun CineShade(modifier: Modifier = Modifier, bottomFrom: Float = 0.42f, bottomTo: Float = 0.80f) {
    Box(modifier.background(Brush.horizontalGradient(0f to Col.Bg.copy(alpha = 0.94f), 0.28f to Col.Bg.copy(alpha = 0.74f), 0.66f to Color.Transparent))
        .background(Brush.verticalGradient(bottomFrom to Color.Transparent, bottomTo to Col.Bg)))
}

/** Título: el logo original si lo hay; si no, el nombre. Ocupa siempre [maxH] para que nada dé saltos. */
@Composable
fun TitleArt(name: String, art: Tmdb.Art?, ready: Boolean, maxW: Dp, maxH: Dp, fontSize: Int, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val url = art?.logo
    // Null = todavía no se sabe; false = no hay logo o no se ha podido bajar
    var logo by remember(url, ready) { mutableStateOf<Pair<ImageBitmap, Boolean>?>(null) }
    var failed by remember(url, ready) { mutableStateOf(ready && url == null) }
    LaunchedEffect(url, ready) {
        if (url == null) return@LaunchedEffect
        val r = withTimeoutOrNull(4000) {
            ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).allowHardware(false).size(720, 360).build()) as? SuccessResult
        }
        val b = (r?.drawable as? BitmapDrawable)?.bitmap
        if (b == null) failed = true else logo = b.asImageBitmap() to isDark(b)
    }
    Box(modifier.height(maxH), contentAlignment = Alignment.BottomStart) {
        val l = logo
        if (l != null) {
            val ratio = l.first.width.toFloat() / l.first.height.coerceAtLeast(1)
            val h = minOf(maxH, maxW / ratio)
            // Logos negros (pensados para fondo blanco): se pintan en blanco
            Image(l.first, name, contentScale = ContentScale.Fit, colorFilter = if (l.second) ColorFilter.tint(Color.White) else null,
                modifier = Modifier.size(h * ratio, h))
        } else if (failed) {
            Text(name, fontFamily = InterDisplay, fontSize = fontSize.sp, fontWeight = FontWeight.Bold, color = Col.Text,
                maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = (fontSize * 1.12f).sp, letterSpacing = (-0.8).sp)
        }
    }
}

/** ¿El logo es oscuro? Se miran unos cuantos puntos que no sean transparentes. */
private fun isDark(b: android.graphics.Bitmap): Boolean {
    var n = 0; var sum = 0.0
    for (i in 0 until 40) for (j in 0 until 20) {
        val p = b.getPixel(i * (b.width - 1) / 39, j * (b.height - 1) / 19)
        if ((p ushr 24) < 140) continue
        n++; sum += 0.299 * ((p shr 16) and 255) + 0.587 * ((p shr 8) and 255) + 0.114 * (p and 255)
    }
    return n > 0 && sum / n < 60
}

/** Imágenes de TMDB de un título; [ready] cuando ya se sabe si hay o no. */
class ArtState(val art: Tmdb.Art?, val ready: Boolean)

@Composable
fun rememberArt(item: Item?, tmdbHint: String? = null): ArtState {
    val st by produceState(ArtState(item?.let { Tmdb.artCached(it) }, item != null && Tmdb.artCached(item) != null), item?.key) {
        val it0 = item ?: return@produceState
        Tmdb.artCached(it0)?.let { a -> value = ArtState(a, true); return@produceState }
        value = ArtState(null, false)
        value = ArtState(withTimeoutOrNull(2500) { Tmdb.art(it0, tmdbHint) }, true)
    }
    return st
}

/** Destacados que van pasando solos. */
class Featured(val items: List<Item>, val index: Int, val next: () -> Unit) {
    val current: Item? get() = items.getOrNull(index)
    val following: Item? get() = if (items.size > 1) items[(index + 1) % items.size] else null
}

@Composable
fun rememberFeatured(items: List<Item>, running: Boolean): Featured {
    var i by remember(items) { mutableIntStateOf(0) }
    LaunchedEffect(items, running, i) {
        if (!running || items.size < 2) return@LaunchedEffect
        delay(9000)
        // Si estás moviéndote con el mando, se espera: que no cambie justo al ir a pulsar
        while (android.os.SystemClock.uptimeMillis() - com.noirplus.tv.KeyClock.last < 3000) delay(500)
        i = (i + 1) % items.size
    }
    return Featured(items, i) { if (items.isNotEmpty()) i = (i + 1) % items.size }
}

/**
 * Pantalla con portada. Con [actions] (Inicio) la portada ocupa casi todo y la primera fila asoma por abajo;
 * al bajar, las filas suben y arriba queda la ficha de la carátula elegida. Sin [actions], siempre recogida.
 */
@Composable
fun CineScreen(
    featured: Featured,
    chosen: Item?,
    emptyTitle: String,
    onTop: () -> Unit,
    actions: (@Composable (Item) -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val d = LocalDims.current
    val rail = LocalRail.current
    val level = animLevel()
    val ctx = LocalContext.current
    val canTall = actions != null
    // Lo que sigues viendo: en la portada de Inicio o de fondo de todo
    val place = Mini.place(LocalNav.current)
    val mini = Mini.session.value.takeIf { canTall && place == Mini.HERO }
    val behind = place == Mini.BACK
    var tall by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(canTall) }
    val shown = chosen ?: featured.current

    // Al recorrer una fila la cabecera espera a que te detengas: sin tirones ni descargas de más
    var item by remember { mutableStateOf(shown) }
    LaunchedEffect(shown?.key) {
        if (item != null && chosen != null) delay(320)
        item = shown
    }
    // Los botones cambian de título un poco después que la imagen: si pulsas justo en el cambio, vale el que veías
    var acting by remember { mutableStateOf(shown) }
    LaunchedEffect(item?.key) { if (acting != null) delay(600); acting = item }

    val art = rememberArt(item)
    val details by produceState<Details?>(null, item?.key) {
        value = null
        val it0 = item ?: return@produceState
        val src = Repo.source ?: return@produceState
        if (it0.kind == Kind.LIVE) return@produceState
        delay(if (chosen != null) 300 else 0)
        value = runCatching { if (it0.kind == Kind.MOVIE) src.movieDetails(it0) else src.seriesDetails(it0)?.details }.getOrNull()
    }
    // La imagen se decide una sola vez por título: primero la de TMDB, luego la del proveedor y, si no, la carátula
    val photo by produceState<String?>(null, item?.key, art.ready, details) {
        val it0 = item ?: return@produceState
        if (it0.kind == Kind.LIVE) { value = it0.image; return@produceState }
        if (!art.ready) return@produceState
        val a = art.art?.backdrop
        if (a != null) { value = a; return@produceState }
        if (details == null) delay(1500)
        value = details?.backdrop ?: it0.image
    }
    // El siguiente destacado se va preparando para que el cambio sea instantáneo
    LaunchedEffect(featured.following?.key, chosen == null) {
        if (chosen != null) return@LaunchedEffect
        val n = featured.following ?: return@LaunchedEffect
        delay(2500)
        runCatching { Tmdb.art(n)?.backdrop?.let { ctx.imageLoader.enqueue(photoRequest(ctx, it)) } }
    }

    val t by animateFloatAsState(if (tall) 1f else 0f, tween(if (level == 0) 0 else 340, easing = FastOutSlowInEasing), label = "tall")

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val small = 232.dp                       // donde empiezan las filas con la portada recogida
        val big = maxHeight - 118.dp             // y con la portada abierta: solo asoma la primera
        val btnY = big - 50.dp
        val btnFr = remember { FocusRequester() }
        val fm = LocalFocusManager.current
        Box(Modifier.fillMaxSize().bleedStart(rail)) {
            if (mini != null) MiniHeroVideo(mini)
            else if (!behind) {
                CinePhoto(photo, zoom = tall, modifier = Modifier.fillMaxSize())
                CineShade(Modifier.fillMaxSize())
            }
            // Con la portada recogida, la imagen se queda arriba y se funde antes con el negro
            if (!behind) Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - t }
                .background(Brush.verticalGradient(0.06f to Color.Transparent, 0.38f to Col.Bg)))
        }

        // Recogida: ficha breve de la carátula elegida
        Box(Modifier.graphicsLayer { alpha = (1f - t * 2f).coerceIn(0f, 1f) }.padding(start = d.edge, top = 22.dp).fillMaxWidth(0.56f).height(small - 26.dp)) {
            if (!tall || t < 1f) CineInfo(item, details, art, emptyTitle, big = false, level = level)
        }
        if (canTall) {
            // Abierta: logo grande, datos y sinopsis encima de los botones
            Box(Modifier.graphicsLayer { alpha = (t * 2f - 1f).coerceIn(0f, 1f); translationY = (1f - t) * -40.dp.toPx() }
                .padding(start = d.edge).width(560.dp).height(btnY - 14.dp), contentAlignment = Alignment.BottomStart) {
                if (mini != null) MiniHeroText(mini)
                else if (tall || t > 0f) CineInfo(item, details, art, emptyTitle, big = true, level = level)
            }
            Box(Modifier.padding(start = d.edge, top = btnY).graphicsLayer {
                alpha = (t * 2f - 1f).coerceIn(0f, 1f)
                // Recogida, los botones esperan (invisibles) justo encima de las filas: al subir, se llega a ellos
                translationY = (1f - t) * (small - 40.dp - btnY).toPx()
            }.onFocusChanged { if (it.hasFocus) tall = true }
                // Abajo, estés en el botón que estés, lleva a la primera carátula de la fila
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown || ev.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_DPAD_DOWN) return@onPreviewKeyEvent false
                    runCatching { btnFr.requestFocus() }
                    fm.moveFocus(FocusDirection.Down)
                }
                .focusRequester(btnFr).focusGroup()) { if (mini != null) MiniHeroActions() else acting?.let { actions?.invoke(it) } }
            if (mini == null && chosen == null && featured.items.size > 1) Row(
                Modifier.align(Alignment.TopEnd).padding(top = btnY + 12.dp, end = d.edge).graphicsLayer { alpha = (t * 2f - 1f).coerceIn(0f, 1f) },
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                featured.items.indices.forEach { i ->
                    val a by animateFloatAsState(if (i == featured.index) 1f else 0.32f, tween(if (level == 0) 0 else 300), label = "dot")
                    Box(Modifier.size(7.dp).graphicsLayer { alpha = a }.clip(RoundedCornerShape(50)).background(Color.White))
                }
            }
        }

        val state = rememberLazyListState()
        val top = TvTabs.toTop.intValue
        val seenTop = remember { intArrayOf(top) }
        LaunchedEffect(top) {
            if (top != seenTop[0]) {
                seenTop[0] = top; delay(30)
                runCatching { state.scrollToItem(0) }
                onTop()
                if (canTall) tall = true
            }
        }
        Box(Modifier.padding(top = small).fillMaxSize().graphicsLayer { translationY = t * (big - small).toPx() }
            .onFocusChanged { if (it.hasFocus) tall = false }) {
            TvRowScroll {
                LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = d.bottomPad + 120.dp)) { content() }
            }
            // Los nombres de la fila anterior se desvanecen bajo la cabecera, en vez de quedar cortados
            val scrolled by remember { derivedStateOf { state.firstVisibleItemIndex > 0 || (canTall && state.firstVisibleItemScrollOffset > 0) } }
            if (scrolled && !tall && !behind) Box(Modifier.fillMaxWidth().height(26.dp).background(Brush.verticalGradient(0f to Col.Bg, 0.5f to Col.Bg.copy(alpha = 0.85f), 1f to Color.Transparent)))
        }
    }
}

@Composable
private fun CineInfo(item: Item?, details: Details?, art: ArtState, emptyTitle: String, big: Boolean, level: Int) {
    AnimatedContent(
        targetState = item,
        contentKey = { it?.key },
        transitionSpec = {
            when {
                // La portada: el logo y el texto entran un instante después que la imagen
                big && level >= 2 -> (fadeIn(tween(420, delayMillis = 260)) + slideInVertically(tween(420, delayMillis = 260)) { it / 14 }) togetherWith fadeOut(tween(160))
                big && level == 1 -> fadeIn(tween(250, delayMillis = 100)) togetherWith fadeOut(tween(100))
                else -> fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            }
        },
        label = "cineInfo",
    ) { it0 ->
        // El contenido que se va conserva lo suyo; el que entra, lo nuevo
        val own = it0?.key == item?.key
        val a = if (own) art else remember { ArtState(it0?.let { i -> Tmdb.artCached(i) }, true) }
        val det = if (own) details else null
        if (it0 == null) {
            Text(emptyTitle, fontFamily = InterDisplay, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Col.Text, letterSpacing = (-0.8).sp)
            return@AnimatedContent
        }
        Column {
            TitleArt(it0.name, a.art, a.ready || it0.kind == Kind.LIVE, maxW = if (big) 440.dp else 330.dp, maxH = if (big) 132.dp else 74.dp, fontSize = if (big) 40 else 30)
            Row(Modifier.padding(top = if (big) 12.dp else 6.dp).height(30.dp), verticalAlignment = Alignment.CenterVertically) {
                MetaLine(year = det?.year ?: it0.year, rating = det?.rating ?: it0.rating, genre = det?.genre?.split(',', '/')?.take(2)?.joinToString(", ") { g -> g.trim() }?.takeIf { g -> g.isNotBlank() },
                    duration = det?.duration)
                PlatformBadge(it0, Modifier.padding(start = 10.dp))
            }
            val plot = det?.plot ?: it0.plot
            Text(plot ?: "", color = Col.Text.copy(alpha = 0.86f), fontSize = if (big) 14.sp else 13.sp, lineHeight = if (big) 20.sp else 18.sp,
                minLines = if (big) 3 else 1, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
