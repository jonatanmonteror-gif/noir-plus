package com.noirplus.desktop.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.noirplus.desktop.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Portada «de cine»: imagen a toda la ventana (también por debajo del menú), logo del título y las filas asomando.
 * Solo se anima movimiento y transparencia.
 */

/** Ancho del menú de la izquierda. */
val SIDE = 230.dp

@Composable
fun animLevel(): Int { Store.changes.intValue; return Store.animLevel }

/** Se dibuja también por debajo del menú, hasta el borde de la ventana. */
fun Modifier.bleedStart(w: Dp = SIDE) = layout { m, c ->
    val extra = w.roundToPx()
    val p = m.measure(c.copy(minWidth = c.maxWidth + extra, maxWidth = c.maxWidth + extra))
    layout(c.maxWidth, p.height) { p.place(-extra, 0) }
}

private suspend fun loadPhoto(ctx: PlatformContext, url: String, w: Int = 1280, h: Int = 720): ImageBitmap? = runCatching {
    val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(url).size(w, h).build()) as? SuccessResult
    r?.image?.let { i -> withContext(Dispatchers.Default) { i.toBitmap().asComposeImageBitmap() } }
}.getOrNull()

/** Imagen con fundido (siempre de foto a foto, nunca a un hueco negro) y un acercamiento muy lento. */
@Composable
fun CinePhoto(url: String?, zoom: Boolean, modifier: Modifier = Modifier) {
    val level = animLevel()
    val ctx = LocalPlatformContext.current
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) { if (url != null) img = loadPhoto(ctx, url) ?: img }
    Crossfade(img, modifier.clipToBounds(), animationSpec = tween(when (level) { 0 -> 0; 1 -> 350; else -> 900 }), label = "cine") { b ->
        val z = remember { Animatable(1f) }
        LaunchedEffect(zoom, level) { if (zoom && level >= 2 && b != null) z.animateTo(1.07f, tween(14_000, easing = LinearEasing)) }
        if (b != null) Image(b, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, filterQuality = FilterQuality.Medium,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = z.value; scaleY = z.value })
    }
}

@Composable
fun CineShade(modifier: Modifier = Modifier, bottomFrom: Float = 0.5f, bottomTo: Float = 1f) {
    Box(modifier.background(Brush.horizontalGradient(0f to Col.Bg.copy(alpha = 0.95f), 0.30f to Col.Bg.copy(alpha = 0.72f), 0.68f to Color.Transparent))
        .background(Brush.verticalGradient(bottomFrom to Color.Transparent, bottomTo to Col.Bg)))
}

/** Imágenes de TMDB de un título; [ready] cuando ya se sabe si hay o no. */
class ArtState(val art: Tmdb.Art?, val ready: Boolean)

@Composable
fun rememberArt(item: Item?, hint: String? = null): ArtState {
    val st by produceState(ArtState(item?.let { Tmdb.artCached(it) }, item != null && Tmdb.artCached(item) != null), item?.key) {
        val it0 = item ?: return@produceState
        Tmdb.artCached(it0)?.let { a -> value = ArtState(a, true); return@produceState }
        value = ArtState(null, false)
        value = ArtState(withTimeoutOrNull(2500) { Tmdb.art(it0, hint) }, true)
    }
    return st
}

/** Título: el logo original si lo hay; si no, el nombre. Ocupa siempre [maxH] para que nada dé saltos. */
@Composable
fun TitleArt(name: String, st: ArtState, maxW: Dp, maxH: Dp, fontSize: Int, modifier: Modifier = Modifier) {
    val ctx = LocalPlatformContext.current
    val url = st.art?.logo
    var logo by remember(url, st.ready) { mutableStateOf<Pair<ImageBitmap, Boolean>?>(null) }
    var failed by remember(url, st.ready) { mutableStateOf(st.ready && url == null) }
    LaunchedEffect(url, st.ready) {
        if (url == null) return@LaunchedEffect
        val b = withTimeoutOrNull(4000) { loadPhoto(ctx, url, 720, 360) }
        if (b == null) failed = true else logo = b to withContext(Dispatchers.Default) { isDark(b) }
    }
    Box(modifier.height(maxH), contentAlignment = Alignment.BottomStart) {
        val l = logo
        if (l != null) {
            val ratio = l.first.width.toFloat() / l.first.height.coerceAtLeast(1)
            val h = minOf(maxH, maxW / ratio)
            // Logos negros (pensados para fondo blanco): se pintan en blanco
            Image(l.first, name, contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium,
                colorFilter = if (l.second) ColorFilter.tint(Color.White) else null, modifier = Modifier.size(h * ratio, h))
        } else if (failed) Text(name, color = Col.Text, fontSize = fontSize.sp, fontFamily = InterDisplay, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = (fontSize * 1.1f).sp)
    }
}

private fun isDark(b: ImageBitmap): Boolean {
    val m = b.toPixelMap()
    var n = 0; var sum = 0f
    for (i in 0 until 40) for (j in 0 until 20) {
        val c = m[i * (b.width - 1) / 39, j * (b.height - 1) / 19]
        if (c.alpha < 0.55f) continue
        n++; sum += 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
    }
    return n > 0 && sum / n < 0.235f
}

/** Fondo de las fichas: la imagen a toda la ventana, también por debajo del menú. */
@Composable
fun DetailBackdrop(item: Item, details: Details?, dim: () -> Float = { 0f }) {
    val st = rememberArt(item, details?.tmdbId)
    val url = st.art?.backdrop ?: if (st.ready) details?.backdrop ?: item.image else null
    Box(Modifier.fillMaxSize().bleedStart()) {
        CinePhoto(url, zoom = false, modifier = Modifier.fillMaxSize())
        CineShade(Modifier.fillMaxSize(), bottomFrom = 0.40f)
        // Al bajar por los capítulos la imagen se apaga, para que se lean bien
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = dim() }.background(Col.Bg))
    }
}

/** Inicio: portada con los destacados y las filas debajo. */
@Composable
fun CineHome(featured: List<Item>, rows: LazyListScope.() -> Unit) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val ctx = LocalPlatformContext.current
    val level = animLevel()
    val state = rememberLazyListState()
    val changes = Store.changes.intValue
    var index by remember(featured) { mutableIntStateOf(0) }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    // Con el ratón encima de los botones no cambia: que no se ponga otro justo al ir a pulsar
    LaunchedEffect(featured, hovered, index) {
        if (hovered || featured.size < 2) return@LaunchedEffect
        delay(9000); index = (index + 1) % featured.size
    }
    val item = featured.getOrNull(index)
    val art = rememberArt(item)
    val details by produceState<Details?>(null, item?.key) {
        value = null
        val h = item ?: return@produceState
        value = runCatching { if (h.kind == Kind.MOVIE) Repo.source?.movieDetails(h) else Repo.source?.seriesDetails(h)?.details }.getOrNull()
    }
    val photo by produceState<String?>(null, item?.key, art.ready, details) {
        val h = item ?: return@produceState
        if (!art.ready) return@produceState
        val a = art.art?.backdrop
        if (a != null) { value = a; return@produceState }
        if (details == null) delay(1500)
        value = details?.backdrop ?: h.image
    }
    LaunchedEffect(index, featured) {
        val n = featured.getOrNull((index + 1) % featured.size.coerceAtLeast(1)) ?: return@LaunchedEffect
        delay(2500)
        runCatching { Tmdb.art(n)?.backdrop?.let { loadPhoto(ctx, it) } }
    }

    fun play(h: Item) {
        val src = Repo.source ?: return
        if (h.kind == Kind.MOVIE) {
            nav.push(Screen.Player(PlayRequest(url = src.streamUrl(h), title = h.name, key = h.key, image = h.image, isLive = false, startMs = Store.progress(h.key)?.position ?: 0L)))
            return
        }
        scope.launch {
            // Series: el capítulo por el que vas o, si no has empezado, el primero
            val eps = runCatching { src.seriesDetails(h) }.getOrNull()?.seasons?.values?.flatten().orEmpty()
            val last = Store.history().firstOrNull { it.parent == h.key }
            val i = eps.indexOfFirst { "EP:${it.id}" == last?.key }.coerceAtLeast(0)
            val ep = eps.getOrNull(i)
            if (ep == null) nav.push(Screen.Detail(h))
            else nav.push(Screen.Player(PlayRequest(url = src.episodeUrl(ep), title = "${h.name} · T${ep.season} E${ep.number}", key = "EP:${ep.id}",
                image = ep.image ?: h.image, isLive = false, startMs = if (last?.key == "EP:${ep.id}") last.position else 0L, parent = h.key,
                episodes = eps, episodeIndex = i, seriesName = h.name)))
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val heroH = (maxHeight - 150.dp).coerceIn(440.dp, 1100.dp)
        // Al bajar, la imagen se queda un poco atrás y se apaga
        Box(Modifier.fillMaxWidth().height(heroH + 70.dp).bleedStart().graphicsLayer {
            val h = heroH.toPx()
            val off = if (state.firstVisibleItemIndex == 0) state.firstVisibleItemScrollOffset.toFloat() else h * 2
            translationY = if (level == 0) -off else -off * 0.45f
            alpha = (1f - off / (h * 0.85f)).coerceIn(0f, 1f)
        }) {
            CinePhoto(photo, zoom = true, modifier = Modifier.fillMaxSize())
            CineShade(Modifier.fillMaxSize())
        }
        LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = 40.dp)) {
            item(key = "hero") {
                Box(Modifier.fillMaxWidth().height(heroH)) {
                    Text(greeting() + (Store.name.takeIf { it.isNotBlank() }?.let { ", $it" } ?: ""), color = Col.Sub, fontSize = 16.sp, fontFamily = Playfair,
                        modifier = Modifier.padding(start = 40.dp, top = 30.dp))
                    Column(Modifier.align(Alignment.BottomStart).padding(start = 40.dp, bottom = 26.dp).width(640.dp)) {
                        AnimatedContent(item, contentKey = { it?.key }, transitionSpec = {
                            when (level) {
                                2 -> (fadeIn(tween(420, delayMillis = 260)) + slideInVertically(tween(420, delayMillis = 260)) { it / 14 }) togetherWith fadeOut(tween(160))
                                1 -> fadeIn(tween(250, delayMillis = 100)) togetherWith fadeOut(tween(100))
                                else -> fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                            }
                        }, label = "info") { h ->
                            if (h == null) { Spacer(Modifier.height(1.dp)); return@AnimatedContent }
                            val own = h.key == item?.key
                            val a = if (own) art else remember { ArtState(Tmdb.artCached(h), true) }
                            val det = if (own) details else null
                            Column {
                                TitleArt(h.name, a, maxW = 480.dp, maxH = 150.dp, fontSize = 46)
                                Text(listOfNotNull(det?.year ?: h.year, det?.genre, det?.duration).filter { it.isNotBlank() }.joinToString("  ·  "),
                                    color = Col.Text.copy(alpha = 0.75f), fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(top = 16.dp))
                                Text(det?.plot ?: h.plot ?: "", color = Col.Text.copy(alpha = 0.88f), fontSize = 16.sp, minLines = 3, maxLines = 3,
                                    overflow = TextOverflow.Ellipsis, lineHeight = 23.sp, modifier = Modifier.padding(top = 10.dp))
                            }
                        }
                        Row(Modifier.padding(top = 18.dp).hoverable(hover), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val fav = remember(changes, item?.key) { item?.let { Store.isFavorite(it) } == true }
                            if (item != null) {
                                NButton("▶  Reproducir", primary = true) { play(item) }
                                NButton("Ver ficha") { nav.push(Screen.Detail(item)) }
                                NButton(if (fav) "✓  En mi lista" else "+  Mi lista") { Store.toggleFavorite(item) }
                            }
                        }
                    }
                    if (featured.size > 1) Row(Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = 34.dp)) {
                        featured.indices.forEach { i ->
                            val a by animateFloatAsState(if (i == index) 1f else 0.35f, tween(if (level == 0) 0 else 300), label = "dot")
                            Box(Modifier.clip(RoundedCornerShape(50)).clickable { index = i }.pointerHoverIcon(PointerIcon.Hand).padding(5.dp)) {
                                Box(Modifier.size(8.dp).graphicsLayer { alpha = a }.clip(RoundedCornerShape(50)).background(Color.White))
                            }
                        }
                    }
                }
            }
            rows()
        }
    }
}
