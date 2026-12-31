package com.noirplus.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

/** Un valor que se puede elegir (1,25×, Castellano…). */
class OptChoice(val label: String, val on: Boolean = false, val font: Int = -1, val pick: () -> Unit)

/** Una de las cosas que se cambian mientras ves algo (audio, velocidad…), con lo que hay puesto. */
class OptItem(val key: String, val label: String, val icon: Int?, val value: String, val choices: List<OptChoice>, val note: String? = null,
    val episodes: List<OptEpisode> = emptyList(), val onEpisode: (Int) -> Unit = {},
    /** No tiene valores: abre otras opciones. */
    val open: (() -> Unit)? = null,
    /** Sin fondo, solo el texto (el botón «Más»). */
    val plain: Boolean = false)

/** Un capítulo de la serie que estás viendo. [index]: su puesto en toda la serie. */
class OptEpisode(val index: Int, val season: Int, val title: String, val image: String?, val seen: Float, val now: Boolean)

/**
 * Tele: opciones mientras ves algo, abajo y centradas, justo encima del tiempo.
 * Izquierda y derecha eligen qué cambiar; arriba pasa a sus valores; OK lo pone. Atrás lo cierra (PlayerScreen).
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun OptionStrip(
    title: String,
    items: List<OptItem>,
    start: String,
    level: Int,
    position: () -> Long,
    duration: () -> Long,
    onOutside: () -> Unit,
) {
    if (items.isEmpty()) return
    var sel by remember(level) { mutableStateOf(start) }
    val item = items.firstOrNull { it.key == sel } ?: items.first()
    val has = item.choices.isNotEmpty() || item.episodes.isNotEmpty()
    val chipFr = remember { FocusRequester() }
    val valueFr = remember { FocusRequester() }
    LaunchedEffect(level) {
        delay(120)
        runCatching { chipFr.requestFocus() }
    }
    var pos by remember { mutableLongStateOf(position()) }
    var dur by remember { mutableLongStateOf(duration()) }
    LaunchedEffect(Unit) { while (true) { pos = position(); dur = duration(); delay(500) } }
    val show = remember { Animatable(0f) }
    LaunchedEffect(Unit) { show.animateTo(1f, tween(170)) }

    Box(Modifier.fillMaxSize().graphicsLayer { alpha = show.value }.pointerInput(Unit) { detectTapGestures { onOutside() } }) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (item.episodes.isNotEmpty()) 500.dp else 370.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f), Color.Black.copy(alpha = 0.94f)))))
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().graphicsLayer { translationY = (1f - show.value) * 24.dp.toPx() }
                .padding(horizontal = 56.dp).padding(bottom = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (title.isNotBlank()) Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            // Siempre el mismo alto: así el título no da saltos al pasar por «Más»
            Column(Modifier.heightIn(min = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
            item.note?.let { Text(it, color = Color(0xFFD6D6DC), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = if (has) 8.dp else 6.dp)) }
            if (item.episodes.isNotEmpty()) EpisodePicker(item.episodes, valueFr, chipFr, item.onEpisode)
            else if (has) key(level, item.key) {
                val cur = item.choices.indexOfFirst { it.on }.let { if (it >= 0) it else item.choices.size / 2 }
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(Color(0xF0151518)).horizontalScroll(rememberScrollState()).padding(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item.choices.forEachIndexed { i, c ->
                        Focusable(
                            Modifier.focusProperties {
                                down = FocusRequester.Cancel
                                up = FocusRequester.Cancel
                                if (i == 0) left = FocusRequester.Cancel
                                if (i == item.choices.lastIndex) right = FocusRequester.Cancel
                            }.onArrow(down = { chipFr.go() }),
                            shape = RoundedCornerShape(50), focusScale = 1f, focusRequester = if (i == cur) valueFr else null, onClick = c.pick,
                        ) { f ->
                            Text(
                                c.label,
                                Modifier.background(if (f) Color.White else if (c.on) Color.White.copy(alpha = 0.24f) else Color.Transparent)
                                    .padding(horizontal = 14.dp, vertical = 8.dp).widthIn(max = 230.dp),
                                color = if (f) Color.Black else if (c.on) Color.White else Color(0xFFC9C9D0),
                                fontFamily = if (c.font >= 0) subFontFamily(c.font) else null,
                                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            }
            Spacer(Modifier.height(11.dp))
            key(level) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items.forEachIndexed { i, o ->
                        val mine = o.key == item.key
                        Focusable(
                            Modifier.focusProperties {
                                up = FocusRequester.Cancel
                                down = FocusRequester.Cancel
                                if (i == 0) left = FocusRequester.Cancel
                                if (i == items.lastIndex) right = FocusRequester.Cancel
                            }.onArrow(up = { val open = o.open; if (open != null) open() else if (has) valueFr.go() }),
                            shape = RoundedCornerShape(50), focusScale = 1f, focusRequester = if (mine) chipFr else null,
                            onFocus = { sel = o.key },
                            onClick = { val open = o.open; if (open != null) open() else if (mine && has) valueFr.go() else sel = o.key },
                        ) { f ->
                            if (o.plain) {
                                // Sin fondo: elegido, el texto en blanco y una raya debajo
                                Box(Modifier.height(42.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                                    Text(o.label, color = if (f) Color.White else Color(0xFFB4B4BC), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    if (f) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).width(24.dp).height(2.dp).clip(RoundedCornerShape(50)).background(Color.White))
                                }
                                return@Focusable
                            }
                            val ink = if (f) Color.Black else Color.White
                            Row(
                                Modifier.height(42.dp).background(if (f) Color.White else if (mine) Color(0xFF4A4A51) else Color(0xE026262B)).padding(horizontal = 13.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                o.icon?.let { Image(painterResource(it), null, Modifier.size(17.dp), colorFilter = ColorFilter.tint(ink)) }
                                Text(o.label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                if (o.value.isNotEmpty()) Text(o.value, color = if (f) Color.Black.copy(alpha = 0.6f) else Color(0xFFB4B4BC), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                            }
                        }
                    }
                }
            }
            if (dur > 0) {
                Row(Modifier.padding(top = 20.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(clock(pos), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.26f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth((pos.toFloat() / dur).coerceIn(0f, 1f)).background(Color.White))
                    }
                    Text(clock(dur), color = Col.Sub, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

private fun FocusRequester.go() { runCatching { requestFocus() } }

/** Arriba y abajo van a donde toca, esté o no a la vista. */
private fun Modifier.onArrow(up: (() -> Unit)? = null, down: (() -> Unit)? = null): Modifier = onPreviewKeyEvent { e ->
    val go = when (e.key) { Key.DirectionUp -> up; Key.DirectionDown -> down; else -> null } ?: return@onPreviewKeyEvent false
    if (e.type == KeyEventType.KeyDown) go()
    true
}

/** Los capítulos de la serie: se abre por el que estás viendo. Arriba, las temporadas (si hay más de una). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun EpisodePicker(all: List<OptEpisode>, cardFr: FocusRequester, chipFr: FocusRequester, onPick: (Int) -> Unit) {
    val seasons = remember(all) { all.map { it.season }.distinct() }
    var season by remember(all) { mutableIntStateOf(all.firstOrNull { it.now }?.season ?: seasons.first()) }
    val seasonFr = remember { FocusRequester() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (seasons.size > 1) Row(
            Modifier.padding(bottom = 12.dp).clip(RoundedCornerShape(50)).background(Color(0xF0151518)).horizontalScroll(rememberScrollState()).padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            seasons.forEachIndexed { i, n ->
                Focusable(
                    Modifier.focusProperties {
                        up = FocusRequester.Cancel; down = FocusRequester.Cancel
                        if (i == 0) left = FocusRequester.Cancel
                        if (i == seasons.lastIndex) right = FocusRequester.Cancel
                    }.onArrow(down = { cardFr.go() }),
                    shape = RoundedCornerShape(50), focusScale = 1f, focusRequester = if (n == season) seasonFr else null, onClick = { season = n },
                ) { f ->
                    Text("Temporada $n", Modifier.background(if (f) Color.White else if (n == season) Color.White.copy(alpha = 0.24f) else Color.Transparent)
                        .padding(horizontal = 13.dp, vertical = 7.dp), color = if (f) Color.Black else Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        key(all, season) {
            val list = remember { all.filter { it.season == season } }
            var at by remember { mutableIntStateOf(list.indexOfFirst { it.now }.coerceAtLeast(0)) }
            val state = rememberLazyListState((at - 2).coerceAtLeast(0))
            LazyRow(Modifier.fillMaxWidth(), state = state, horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                itemsIndexed(list, key = { _, e -> e.index }) { i, e ->
                    Focusable(
                        Modifier.width(176.dp).focusProperties {
                            up = FocusRequester.Cancel; down = FocusRequester.Cancel
                            if (i == 0) left = FocusRequester.Cancel
                            if (i == list.lastIndex) right = FocusRequester.Cancel
                        }.onArrow(up = { if (seasons.size > 1) seasonFr.go() }, down = { chipFr.go() }),
                        shape = RoundedCornerShape(14.dp), focusScale = 1f, focusRequester = if (i == at) cardFr else null,
                        onFocus = { at = i }, onClick = { onPick(e.index) },
                    ) { f ->
                        Column(Modifier.fillMaxWidth().background(if (f) Color.White else Color(0xE026262B))) {
                            Box(Modifier.fillMaxWidth().height(94.dp).background(Color(0xFF1A1A1E))) {
                                AsyncImage(e.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                if (e.now) Text("Viendo", Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(50)).background(Color.White)
                                    .padding(horizontal = 9.dp, vertical = 3.dp), color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                if (e.seen > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.5f))) {
                                    Box(Modifier.fillMaxHeight().fillMaxWidth(e.seen).background(Color.White))
                                }
                            }
                            Text(e.title, Modifier.padding(horizontal = 10.dp, vertical = 7.dp), color = if (f) Color.Black else Color.White,
                                fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
