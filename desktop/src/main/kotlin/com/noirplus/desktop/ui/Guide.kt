package com.noirplus.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.noirplus.desktop.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private class GuideRow(val ch: LiveIndex.Channel, val number: Int, val epg: Epg.Chan)

private const val SLOT = 30 * 60_000L
private const val SPAN_H = 26
private const val G_FAV = "__fav"
private const val G_MPLUS = "__mplus"

fun kindColor(kind: String): Color {
    val k = kind.lowercase()
    return when {
        k.startsWith("cine") -> Color(0xFFE0A43A)
        k.startsWith("serie") -> Color(0xFFA77BE0)
        k.startsWith("deporte") || k.startsWith("sport") || k.startsWith("football") -> Color(0xFF4CC38A)
        k.startsWith("informa") || k.startsWith("noticia") -> Color(0xFF4F9DE8)
        k.startsWith("infantil") -> Color(0xFFF07AAE)
        k.startsWith("document") -> Color(0xFF3FB8B0)
        k.startsWith("música") || k.startsWith("musica") -> Color(0xFFEF6B5B)
        k.isEmpty() -> Color.White.copy(alpha = 0.18f)
        else -> Color(0xFF9AA0A6)
    }
}

private val hm = SimpleDateFormat("HH:mm", Locale("es", "ES"))
fun hhmm(t: Long): String = hm.format(Date(t))

private fun dayWord(t: Long, now: Long): String {
    val a = Calendar.getInstance().apply { timeInMillis = now }
    val b = Calendar.getInstance().apply { timeInMillis = t }
    val diff = (b.get(Calendar.YEAR) * 400 + b.get(Calendar.DAY_OF_YEAR)) - (a.get(Calendar.YEAR) * 400 + a.get(Calendar.DAY_OF_YEAR))
    return when (diff) { 0 -> "Hoy"; 1 -> "Mañana"; -1 -> "Ayer"; else -> SimpleDateFormat("EEE d", Locale("es", "ES")).format(Date(t)) }
}

private val ACCENT = Color(0xFFE5484D)

/** «Programación»: parrilla de TV de tus canales. Pasa el ratón para ver la ficha; clic para ver el canal. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuideScreen() {
    val src = Repo.source ?: return Message("No hay ninguna lista configurada")
    val nav = LocalNav.current
    val dv = Repo.dataVersion.intValue
    val changes = Store.changes.intValue
    val overrides = remember(changes) { Store.liveThemes() }
    val index by produceState<LiveIndex.Index?>(null, dv, overrides) {
        value = try {
            withContext(Dispatchers.Default) {
                val names = src.categories(Kind.LIVE).associate { it.id to it.name }
                LiveIndex.build(src.all(Kind.LIVE), { names[it] }, overrides)
            }
        } catch (t: Throwable) { LiveIndex.Index(emptyList()) }
    }
    val epgV = Epg.version.intValue
    var loading by remember { mutableStateOf(!Epg.loaded) }
    LaunchedEffect(Unit) { Epg.ensure(); loading = false }
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(30_000); value = System.currentTimeMillis() } }

    val favs = remember(changes) { Store.favorites().filter { it.kind == Kind.LIVE } }
    val idx = index
    val picks = remember(changes) { Store.mplusPicks() }
    val mplus = remember(idx) { idx?.let { MovistarDial.build(it, picks) } ?: emptyList() }
    val folders = remember(idx) {
        listOf(G_MPLUS to "Movistar+", G_FAV to "★  Favoritos") +
            (idx?.themes ?: emptyList()).filter { it.id != "adult" && it.id != "other" }.map { it.id to it.label }
    }
    var folder by remember { mutableStateOf(G_MPLUS) }
    val rows: List<GuideRow> = remember(idx, folder, epgV, mplus, favs) {
        val i = idx ?: return@remember emptyList()
        val seen = HashSet<Epg.Chan>()
        fun row(ch: LiveIndex.Channel, n: Int, extra: List<String> = emptyList()): GuideRow? {
            val e = Epg.of(ch, extra) ?: return null
            return if (seen.add(e)) GuideRow(ch, n, e) else null
        }
        when (folder) {
            G_MPLUS -> mplus.mapNotNull { row(it.channel, it.dial, MovistarDial.names(it.dial)) }
            G_FAV -> favs.mapIndexedNotNull { n, f -> i.channelOf(f.key)?.let { row(it, n + 1) } }
            else -> i.byTheme(folder).mapIndexedNotNull { n, c -> row(c, n + 1) }
        }
    }

    if (idx == null || (loading && !Epg.loaded)) return Loading()
    if (!Epg.loaded) return Message("No se pudo cargar la programación. Revisa la conexión y vuelve a entrar.")

    val start = remember(now / SLOT) { (now - SLOT) / SLOT * SLOT }
    val end = start + SPAN_H * 3600_000L
    val perMin = 5.dp
    val chanW = 210.dp
    val rowH = 66.dp
    val totalW = perMin * ((end - start) / 60_000L).toFloat()
    val density = LocalDensity.current
    val hs = rememberScrollState()
    val scope = rememberCoroutineScope()
    fun xOf(t: Long) = with(density) { (perMin * ((t - start).coerceAtLeast(0) / 60_000L).toFloat()).roundToPx() }
    LaunchedEffect(rows.isNotEmpty(), start) { if (rows.isNotEmpty()) { delay(50); hs.scrollTo(xOf(now - 15 * 60_000L)) } }

    var hovered by remember { mutableStateOf<Pair<GuideRow, Epg.Prog>?>(null) }
    val shown = hovered ?: rows.firstOrNull()?.let { r -> r.epg.at(now)?.let { r to it } }
    val play: (Int) -> Unit = { i ->
        val list = rows.map { it.ch.item }
        nav.push(Screen.Player(liveRequest(list[i], list, rows.map { it.number })))
    }
    // Avisos puestos (canal@hora): se marcan en la parrilla
    val reminded = remember(changes) { ProgramReminders.all().map { it.id }.toSet() }
    fun rid(r: GuideRow, p: Epg.Prog) = r.ch.item.key + "@" + p.start
    fun remind(r: GuideRow, p: Epg.Prog) = ProgramReminders.toggle(r.ch.item, r.number, p.title, p.start)

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Programación", color = Col.Text, fontSize = 28.sp, fontFamily = InterDisplay, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            GChip("◀  Antes", false) { scope.launch { hs.animateScrollTo((hs.value - xOf(start + 2 * 3600_000L)).coerceAtLeast(0)) } }
            Spacer(Modifier.width(8.dp))
            GChip("Ahora", true) { scope.launch { hs.animateScrollTo(xOf(now - 15 * 60_000L)) } }
            Spacer(Modifier.width(8.dp))
            GChip("Después  ▶", false) { scope.launch { hs.animateScrollTo(hs.value + xOf(start + 2 * 3600_000L)) } }
        }
        GuideHero(shown, now, shown?.let { rid(it.first, it.second) in reminded } == true, { shown?.let { (r, p) -> remind(r, p) } }) {
            shown?.let { s -> rows.indexOf(s.first).takeIf { it >= 0 }?.let(play) }
        }
        FlowRow(Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            folders.forEach { (id, label) -> GChip(label, id == folder) { folder = id; hovered = null } }
        }
        if (rows.isEmpty()) { Message(if (folder == G_FAV) "Ninguno de tus canales favoritos tiene guía." else "No hay programación para estos canales."); return@Column }
        Row(Modifier.fillMaxWidth().padding(start = 32.dp)) {
            Box(Modifier.width(chanW).height(26.dp), contentAlignment = Alignment.CenterStart) {
                Text(dayWord(now, now).uppercase(), color = Col.Sub, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            }
            Box(Modifier.weight(1f).horizontalScroll(hs)) {
                Box(Modifier.width(totalW).height(26.dp)) {
                    var t = start
                    while (t < end) {
                        val midnight = hhmm(t) == "00:00"
                        Text(if (midnight) dayWord(t, now) + " 00:00" else hhmm(t), color = if (midnight) Col.Text else Col.Sub, fontSize = 12.sp,
                            fontWeight = if (midnight) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier.offset(x = perMin * ((t - start) / 60_000L).toFloat() + 6.dp).align(Alignment.CenterStart))
                        t += SLOT
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 32.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(rows, key = { i, r -> "$i:${r.ch.key}" }) { i, r ->
                    Row(Modifier.fillMaxWidth().height(rowH)) {
                        Row(Modifier.width(chanW).fillMaxHeight().padding(end = 4.dp).clip(RoundedCornerShape(10.dp)).background(Col.Surface)
                            .clickable { play(i) }.pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(r.number.toString(), color = Col.Sub, fontSize = 12.sp, modifier = Modifier.width(32.dp))
                            Box(Modifier.size(54.dp, 36.dp), contentAlignment = Alignment.Center) {
                                (r.epg.icon ?: r.ch.main.image)?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                            }
                            Text(r.ch.name, color = Col.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, lineHeight = 15.sp,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp).weight(1f))
                        }
                        Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(hs)) {
                            // Clic: lo que está en antena se ve; lo que aún no ha empezado pone (o quita) un aviso
                            Strip(r, start, end, perMin, totalW, now, { rid(r, it) in reminded }, onHover = { p -> hovered = r to p }) { p ->
                                if (p.start > System.currentTimeMillis()) { hovered = r to p; remind(r, p) } else play(i)
                            }
                        }
                    }
                }
            }
            val left = with(density) { (32.dp + chanW).roundToPx() }
            val x = left + xOf(now) - hs.value
            if (x >= left) Box(Modifier.offset { IntOffset(x, 0) }.width(2.dp).fillMaxHeight()
                .background(Brush.verticalGradient(listOf(ACCENT, ACCENT.copy(alpha = 0.15f)))))
        }
    }
}

@Composable
private fun GChip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(label, color = if (on) Color.Black else Col.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick).pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 14.dp, vertical = 7.dp))
}

@Composable
private fun Strip(r: GuideRow, start: Long, end: Long, perMin: Dp, totalW: Dp, now: Long, reminded: (Epg.Prog) -> Boolean, onHover: (Epg.Prog) -> Unit, onClick: (Epg.Prog) -> Unit) {
    val progs = remember(r, start) { r.epg.progs.filter { it.end > start && it.start < end } }
    Box(Modifier.width(totalW).fillMaxHeight()) {
        progs.forEach { p ->
            val a = maxOf(p.start, start); val b = minOf(p.end, end)
            val w = (perMin * ((b - a) / 60_000L).toFloat()).coerceAtLeast(8.dp)
            val airing = p.airing(now); val past = p.end <= now
            val src = remember(p) { MutableInteractionSource() }
            val h by src.collectIsHoveredAsState()
            LaunchedEffect(h) { if (h) onHover(p) }
            Row(
                Modifier.offset(x = perMin * ((a - start) / 60_000L).toFloat()).width(w).fillMaxHeight().padding(end = 3.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(when { h -> Color.White; airing -> Col.Surface2; else -> Col.Surface.copy(alpha = if (past) 0.55f else 1f) })
                    .hoverable(src).clickable(interactionSource = src, indication = null) { onClick(p) }.pointerHoverIcon(PointerIcon.Hand),
            ) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(kindColor(p.kind).copy(alpha = if (past && !h) 0.4f else 1f)))
                if (w > 26.dp) Column(Modifier.padding(horizontal = 8.dp, vertical = 7.dp).weight(1f)) {
                    Text(p.title, color = if (h) Color.Black else if (past) Col.Sub else Col.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(hhmm(p.start) + if (airing) "  ·  ahora" else if (reminded(p)) "  ·  aviso puesto" else "", color = if (h) Color.Black.copy(alpha = 0.6f) else Col.Sub, fontSize = 11.sp,
                        maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                    if (airing) Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(50))
                        .background(if (h) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.12f))) {
                        Box(Modifier.fillMaxWidth(p.progress(now)).fillMaxHeight().background(if (h) Color.Black else ACCENT))
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideHero(sel: Pair<GuideRow, Epg.Prog>?, now: Long, reminded: Boolean, onRemind: () -> Unit, onPlay: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(186.dp).padding(horizontal = 32.dp, vertical = 14.dp)) {
        if (sel == null) { Text("Pasa el ratón por un programa para ver su ficha. Clic en uno que aún no ha empezado: te avisamos.", color = Col.Sub, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center)); return@Box }
        val (r, p) = sel
        val airing = p.airing(now)
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.size(120.dp, 80.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.06f)).padding(8.dp),
                contentAlignment = Alignment.Center) {
                (r.epg.icon ?: r.ch.main.image)?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
            }
            Column(Modifier.padding(start = 22.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (airing) Text("AHORA", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                        modifier = Modifier.padding(end = 8.dp).clip(RoundedCornerShape(4.dp)).background(ACCENT).padding(horizontal = 6.dp, vertical = 2.dp))
                    Text("${dayWord(p.start, now)} · ${hhmm(p.start)} – ${hhmm(p.end)}  ·  ${r.number}  ${r.ch.name}", color = Col.Sub, fontSize = 13.sp, maxLines = 1)
                }
                Text(p.title, color = Col.Text, fontFamily = InterDisplay, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                val meta = Epg.prettyInfo(p.info)
                if (meta.isNotEmpty()) Text(meta, color = if (p.kind.isEmpty()) Col.Sub else kindColor(p.kind), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, modifier = Modifier.padding(top = 3.dp))
                if (airing) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(140.dp).height(3.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.15f))) {
                        Box(Modifier.fillMaxWidth(p.progress(now)).fillMaxHeight().background(ACCENT))
                    }
                    Text("quedan ${((p.end - now) / 60_000L).coerceAtLeast(1)} min", color = Col.Sub, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
                }
                if (p.desc.isNotEmpty()) Text(p.desc, color = Col.Text.copy(alpha = 0.78f), fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp).widthIn(max = 900.dp))
            }
            Column(Modifier.align(Alignment.CenterVertically).width(180.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NButton(if (airing) "▶  Ver ahora" else "▶  Ver canal", primary = true, modifier = Modifier.fillMaxWidth()) { onPlay() }
                if (p.start > now) NButton(if (reminded) "Quitar aviso" else "Avisarme", modifier = Modifier.fillMaxWidth()) { onRemind() }
            }
        }
    }
}
