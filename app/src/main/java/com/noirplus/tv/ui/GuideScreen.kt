package com.noirplus.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.noirplus.tv.data.Epg
import com.noirplus.tv.data.Kind
import com.noirplus.tv.data.LiveIndex
import com.noirplus.tv.data.MovistarDial
import com.noirplus.tv.data.PlayRequest
import com.noirplus.tv.data.Repo
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Una fila de la guía: el canal de tu lista, su número y su programación. */
private class GuideRow(val ch: LiveIndex.Channel, val number: Int, val epg: Epg.Chan)

private const val SLOT = 30 * 60_000L
private const val SPAN_H = 26

/** Color de cada tipo de programa (la rayita de la izquierda). */
private fun kindColor(kind: String): Color {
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
private fun hhmm(t: Long) = hm.format(Date(t))

private fun dayWord(t: Long, now: Long): String {
    val a = Calendar.getInstance().apply { timeInMillis = now }
    val b = Calendar.getInstance().apply { timeInMillis = t }
    val diff = (b.get(Calendar.YEAR) * 400 + b.get(Calendar.DAY_OF_YEAR)) - (a.get(Calendar.YEAR) * 400 + a.get(Calendar.DAY_OF_YEAR))
    return when (diff) { 0 -> "Hoy"; 1 -> "Mañana"; -1 -> "Ayer"; else -> SimpleDateFormat("EEE d", Locale("es", "ES")).format(Date(t)) }
}

/** Pestaña «Programación»: la parrilla de los canales de tu lista, con lo que hacen ahora y después. */
@Composable
fun GuideContent() {
    val src = Repo.source ?: return Message("No hay ninguna lista configurada")
    val prefs = Repo.prefs
    val nav = LocalNav.current
    val d = LocalDims.current
    val changes = prefs.changes.intValue
    val overrides = remember(changes) { prefs.liveThemes() }
    val index by liveIndexState(overrides)
    val epgV = Epg.version.intValue
    var loading by remember { mutableStateOf(!Epg.loaded) }
    LaunchedEffect(Unit) { Epg.ensure(); loading = false }
    val now by produceState(System.currentTimeMillis()) {
        while (true) { delay(30_000); value = System.currentTimeMillis() }
    }

    val favs = remember(changes) { prefs.favorites().filter { it.kind == Kind.LIVE } }
    val idx = index
    val picks = remember(changes) { prefs.mplusPicks() }
    val mplus = remember(idx) { idx?.let { MovistarDial.build(it, picks) } ?: emptyList() }
    val folders = remember(idx) {
        listOf(MPLUS to "Movistar+", FAV to "★  Favoritos") +
            (idx?.themes ?: emptyList()).filter { it.id != "adult" && it.id != "other" }.map { it.id to it.label }
    }
    var folder by rememberSaveable { mutableStateOf(MPLUS) }
    val rows: List<GuideRow> = remember(idx, folder, epgV, mplus, favs) {
        val i = idx ?: return@remember emptyList()
        val seen = HashSet<Epg.Chan>()
        fun row(ch: LiveIndex.Channel, n: Int, extra: List<String> = emptyList()): GuideRow? {
            val e = Epg.of(ch, extra) ?: return null
            return if (seen.add(e)) GuideRow(ch, n, e) else null
        }
        when (folder) {
            MPLUS -> mplus.mapNotNull { row(it.channel, it.dial, MovistarDial.names(it.dial)) }
            FAV -> favs.mapIndexedNotNull { n, f -> i.channelOf(f.key)?.let { row(it, n + 1) } }
            else -> i.byTheme(folder).mapIndexedNotNull { n, c -> row(c, n + 1) }
        }
    }

    if (idx == null || (loading && !Epg.loaded)) return Loading()
    if (!Epg.loaded) return Message("No se pudo cargar la programación.\nRevisa la conexión y vuelve a entrar.")

    // Ventana de la parrilla: desde la media hora anterior a ahora, 26 horas
    val start = remember(now / SLOT) { (now - SLOT) / SLOT * SLOT }
    val end = start + SPAN_H * 3600_000L
    val perMin: Dp = when { d.tv -> 4.6.dp; d.compact -> 3.4.dp; else -> 4.2.dp }
    val chanW: Dp = if (d.compact) 78.dp else 200.dp
    val rowH: Dp = if (d.tv) 64.dp else 60.dp
    val totalW: Dp = perMin * ((end - start) / 60_000L).toFloat()
    val density = LocalDensity.current
    val hs = rememberScrollState()
    // Al entrar, la parrilla se coloca en «ahora»
    LaunchedEffect(rows.isNotEmpty(), start) {
        if (rows.isEmpty()) return@LaunchedEffect
        val x = with(density) { (perMin * ((now - start - 10 * 60_000L).coerceAtLeast(0) / 60_000L).toFloat()).roundToPx() }
        delay(50)
        hs.scrollTo(x)
    }

    var picked by remember { mutableStateOf<Pair<GuideRow, Epg.Prog>?>(null) }
    val shown = picked ?: rows.firstOrNull()?.let { r -> r.epg.at(now)?.let { r to it } }
    val play: (Int) -> Unit = { i ->
        val list = rows.map { it.ch.item }
        val ch = list[i]
        nav.push(Screen.Player(PlayRequest(url = src.streamUrl(ch), title = ch.name, key = ch.key, image = ch.image,
            isLive = true, channels = list, channelIndex = i, channelNumbers = rows.map { it.number })))
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun remind(r: GuideRow, p: Epg.Prog) {
        val on = com.noirplus.tv.data.ProgramReminders.toggle(r.ch.item, r.number, p.title, p.start)
        android.widget.Toast.makeText(ctx, if (on) "Te avisaré a las ${hhmm(p.start)} si Noir+ está abierta" else "Aviso quitado",
            android.widget.Toast.LENGTH_SHORT).show()
    }
    // Sin quitarle el foco a las pestañas: se entra en la parrilla bajando con el mando
    val firstFr = remember { FocusRequester() }

    Column(Modifier.fillMaxSize()) {
        GuideHero(shown, now, compact = d.compact, onPlay = shown?.let { s -> { rows.indexOf(s.first).takeIf { it >= 0 }?.let(play) } })
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = d.edge, end = d.edge, top = 6.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            folders.forEach { (id, label) -> CategoryChip(label, id == folder) { folder = id; picked = null } }
        }
        if (rows.isEmpty()) {
            Message(if (folder == FAV) "Ninguno de tus canales favoritos tiene guía." else "No hay programación para estos canales.")
            return@Column
        }
        // Regla de horas
        Row(Modifier.fillMaxWidth().padding(start = if (d.compact) 0.dp else d.edge)) {
            Box(Modifier.width(chanW).height(26.dp).padding(start = if (d.compact) d.edge else 4.dp), contentAlignment = Alignment.CenterStart) {
                Text(dayWord(now, now).uppercase(), color = Col.Sub, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            }
            Box(Modifier.weight(1f).horizontalScroll(hs)) {
                Box(Modifier.width(totalW).height(26.dp)) {
                    var t = start
                    while (t < end) {
                        val x = perMin * ((t - start) / 60_000L).toFloat()
                        val midnight = hhmm(t) == "00:00"
                        Text(if (midnight) dayWord(t, now) + " 00:00" else hhmm(t), color = if (midnight) Col.Text else Col.Sub,
                            fontSize = 12.sp, fontWeight = if (midnight) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier.offset(x = x + 6.dp).align(Alignment.CenterStart))
                        t += SLOT
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val listState = rememberLazyListState()
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(start = if (d.compact) 0.dp else d.edge, bottom = d.bottomPad),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(rows, key = { i, r -> "$i:${r.ch.key}" }) { i, r ->
                    Row(Modifier.fillMaxWidth().height(rowH)) {
                        ChannelCell(r, chanW, compact = d.compact)
                        Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(hs)) {
                            ProgStrip(r, start, end, perMin, totalW, now,
                                firstFr = if (i == 0) firstFr else null,
                                onFocus = { p -> picked = r to p },
                                onClick = { p ->
                                    // Móvil: el primer toque enseña la ficha; el segundo (o «Ver canal») lo pone
                                    when {
                                        !d.tv && picked?.second !== p -> picked = r to p
                                        // Aún no ha empezado: OK pone o quita el aviso
                                        p.start > now -> remind(r, p)
                                        else -> play(i)
                                    }
                                })
                        }
                    }
                }
            }
            // Línea de «ahora»
            val nowX = with(density) { (perMin * ((now - start) / 60_000L).toFloat()).roundToPx() }
            val left = with(density) { (chanW + if (d.compact) 0.dp else d.edge).roundToPx() }
            val x = left + nowX - hs.value
            if (x >= left) Box(
                Modifier.offset { IntOffset(x, 0) }.width(2.dp).fillMaxHeight()
                    .background(Brush.verticalGradient(listOf(Col.Accent, Col.Accent.copy(alpha = 0.15f))))
            )
        }
    }
}

@Composable
private fun ChannelCell(r: GuideRow, w: Dp, compact: Boolean) {
    Row(
        Modifier.width(w).fillMaxHeight().padding(end = 4.dp).clip(RoundedCornerShape(if (compact) 0.dp else 10.dp))
            .background(Col.Surface).padding(horizontal = if (compact) 6.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!compact) Text(r.number.toString(), color = Col.Sub, fontSize = 12.sp, modifier = Modifier.width(30.dp))
        Box(Modifier.size(if (compact) 46.dp else 50.dp, 34.dp), contentAlignment = Alignment.Center) {
            val logo = r.epg.icon ?: r.ch.main.image
            if (logo != null) AsyncImage(logo, r.ch.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            else Text(r.ch.name.take(3), color = Col.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        if (compact) Text(r.number.toString(), color = Col.Sub, fontSize = 10.sp, modifier = Modifier.padding(start = 4.dp))
        else Text(r.ch.name, color = Col.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, lineHeight = 15.sp,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp).weight(1f))
    }
}

@Composable
private fun ProgStrip(
    r: GuideRow, start: Long, end: Long, perMin: Dp, totalW: Dp, now: Long, firstFr: FocusRequester?,
    onFocus: (Epg.Prog) -> Unit, onClick: (Epg.Prog) -> Unit,
) {
    val progs = remember(r, start) { r.epg.progs.filter { it.end > start && it.start < end } }
    Box(Modifier.width(totalW).fillMaxHeight()) {
        progs.forEach { p ->
            val a = maxOf(p.start, start)
            val b = minOf(p.end, end)
            val x = perMin * ((a - start) / 60_000L).toFloat()
            val w = (perMin * ((b - a) / 60_000L).toFloat()).coerceAtLeast(8.dp)
            val airing = p.airing(now)
            val past = p.end <= now
            val changes = Repo.prefs.changes.intValue
            val bell = remember(changes, p) { p.start > now && com.noirplus.tv.data.ProgramReminders.has(r.ch.item, p.start) }
            Focusable(
                Modifier.offset(x = x).width(w).fillMaxHeight().padding(end = 3.dp)
                    .then(if (airing && firstFr != null) Modifier.focusRequester(firstFr) else Modifier),
                shape = RoundedCornerShape(8.dp), focusScale = 1f,
                onFocus = { onFocus(p) }, onClick = { onClick(p) },
            ) { focused ->
                Row(
                    Modifier.fillMaxSize().background(
                        when {
                            focused -> Color.White
                            airing -> Col.Surface2
                            else -> Col.Surface.copy(alpha = if (past) 0.55f else 1f)
                        }
                    ),
                ) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(kindColor(p.kind).copy(alpha = if (past && !focused) 0.4f else 1f)))
                    if (w > 26.dp) Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp).weight(1f)) {
                        Text(p.title, color = if (focused) Color.Black else if (past) Col.Sub else Col.Text, fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(hhmm(p.start) + (if (airing) "  ·  ahora" else "") + (if (bell) "  ·  aviso puesto" else ""), color = if (focused) Color.Black.copy(alpha = 0.6f) else Col.Sub,
                            fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                        if (airing) Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(50))
                            .background(if (focused) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.12f))) {
                            Box(Modifier.fillMaxWidth(p.progress(now)).fillMaxHeight().background(if (focused) Color.Black else Col.Accent))
                        }
                    }
                }
            }
        }
    }
}

/** Cabecera con la ficha del programa elegido (o de lo que hace el primer canal ahora). */
@Composable
private fun GuideHero(sel: Pair<GuideRow, Epg.Prog>?, now: Long, compact: Boolean, onPlay: (() -> Unit)?) {
    val d = LocalDims.current
    Box(
        Modifier.fillMaxWidth().height(if (compact) 168.dp else 190.dp)
            .background(Brush.verticalGradient(listOf(Col.Surface.copy(alpha = 0.9f), Col.Bg))),
    ) {
        if (sel == null) {
            Text("Elige un programa para ver su ficha", color = Col.Sub, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))
            return@Box
        }
        val (r, p) = sel
        val airing = p.airing(now)
        Row(Modifier.fillMaxSize().padding(start = d.edge, end = d.edge, top = if (compact) 10.dp else 16.dp, bottom = 8.dp)) {
            Box(
                Modifier.size(if (compact) 64.dp else 96.dp, if (compact) 46.dp else 64.dp).clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.06f)).padding(6.dp),
                contentAlignment = Alignment.Center,
            ) {
                (r.epg.icon ?: r.ch.main.image)?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
            }
            Column(Modifier.padding(start = if (compact) 12.dp else 20.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (airing) Text("AHORA", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                        modifier = Modifier.padding(end = 8.dp).clip(RoundedCornerShape(4.dp)).background(Col.Accent).padding(horizontal = 6.dp, vertical = 2.dp))
                    Text(
                        "${dayWord(p.start, now)} · ${hhmm(p.start)} – ${hhmm(p.end)}  ·  ${r.number}  ${r.ch.name}",
                        color = Col.Sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(p.title, color = Col.Text, fontFamily = InterDisplay, fontSize = if (compact) 19.sp else 26.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
                    lineHeight = if (compact) 23.sp else 30.sp, modifier = Modifier.padding(top = 4.dp))
                val meta = Epg.prettyInfo(p.info)
                if (meta.isNotEmpty()) Text(meta, color = kindColor(p.kind).let { if (p.kind.isEmpty()) Col.Sub else it }, fontSize = 12.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                if (airing) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(120.dp).height(3.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.15f))) {
                        Box(Modifier.fillMaxWidth(p.progress(now)).fillMaxHeight().background(Col.Accent))
                    }
                    Text("quedan ${((p.end - now) / 60_000L).coerceAtLeast(1)} min", color = Col.Sub, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp))
                }
                if (p.desc.isNotEmpty()) Text(p.desc, color = Col.Text.copy(alpha = 0.78f), fontSize = if (compact) 12.sp else 13.sp,
                    lineHeight = if (compact) 16.sp else 18.sp, maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp))
            }
            if (compact && onPlay != null) Column(Modifier.padding(start = 8.dp).align(Alignment.CenterVertically)) {
                ActionButton(if (airing) "▶  Ver" else "▶  Canal", primary = true) { onPlay() }
                if (!airing && p.start > now) Text("Toca otra vez el\nprograma: aviso", color = Col.Sub, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
            }
            if (!compact) Text(if (p.start > now) "OK: avísame cuando empiece" else "OK para ver el canal", color = Col.Sub, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.Bottom).padding(start = 12.dp))
        }
    }
}
