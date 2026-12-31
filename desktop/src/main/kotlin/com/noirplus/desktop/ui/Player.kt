@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.text.ExperimentalTextApi::class)

package com.noirplus.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.roundToInt
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowPlacement
import com.noirplus.desktop.LocalWindowState
import com.noirplus.desktop.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.base.TrackDescription
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallbackAdapter
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat

/** Opciones de VLC, incluido el estilo de los subtítulos elegido en Ajustes. */
fun vlcArgs(): List<String> {
    val a = mutableListOf("--no-video-title-show", "--quiet", "--avcodec-hw=any",
        // Letra blanca con contorno normal, siempre
        "--sub-text-scale=${Store.subScale}", "--freetype-font=${Store.subFont}", "--freetype-color=16777215",
        "--freetype-outline-thickness=4", "--sub-margin=${subMarginFor(Vlc.lastHeight)}")
    when (Store.subBg) {
        2 -> a += listOf("--freetype-background-opacity=160", "--freetype-background-color=0", "--freetype-shadow-opacity=0")
        1 -> a += listOf("--freetype-background-opacity=0", "--freetype-shadow-opacity=200")
        else -> a += listOf("--freetype-background-opacity=0", "--freetype-shadow-opacity=0")
    }
    return a
}

/**
 * Distancia de los subtítulos desde abajo. Para centrarlos o subirlos arriba hace falta la altura del vídeo
 * (se conoce al empezar a reproducir; el reproductor se reprepara solo una vez con ella).
 */
fun subMarginFor(h: Int): Int = when (Store.subPos) {
    1 -> if (h > 0) (h * 0.46f).toInt() + Store.subMargin - 40 else Store.subMargin
    2 -> if (h > 0) (h * 0.86f).toInt() + Store.subMargin - 40 else Store.subMargin
    else -> Store.subMargin
}.coerceAtLeast(0)

/** Las 3 letras disponibles para los subtítulos. */
val SubFonts = listOf("Segoe UI", "Inter", "Atkinson Hyperlegible", "Verdana", "Arial", "Georgia")

/** ¿Hay VLC instalado? Se comprueba una sola vez. */
object Vlc {
    /** Altura del último vídeo reproducido (para colocar los subtítulos en el centro o arriba). */
    @Volatile var lastHeight = 0
    val available: Boolean by lazy { runCatching { NativeDiscovery().discover() }.getOrDefault(false) }
}

/**
 * Motor de vídeo: VLC dibuja cada fotograma en memoria y Compose lo pinta.
 * Así los controles pueden ir encima del vídeo sin parpadeos.
 */
class VlcVideo {
    val factory = MediaPlayerFactory(*vlcArgs().toTypedArray())
    val mp: EmbeddedMediaPlayer = factory.mediaPlayers().newEmbeddedMediaPlayer()
    val frame = mutableStateOf<ImageBitmap?>(null)
    /** Altura del vídeo que se está reproduciendo. */
    val height = mutableStateOf(0)

    @Volatile private var bitmap: Bitmap? = null
    @Volatile private var bytes: ByteArray? = null
    /** VLC escribe el fotograma en un hilo y la pantalla lo pinta en otro: nunca a la vez. */
    val lock = Any()
    @Volatile var released = false

    init {
        val format = object : BufferFormatCallbackAdapter() {
            override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
                height.value = sourceHeight
                synchronized(lock) {
                    frame.value = null
                    bytes = ByteArray(sourceWidth * sourceHeight * 4)
                    bitmap = Bitmap().apply { allocPixels(ImageInfo(sourceWidth, sourceHeight, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)) }
                }
                return RV32BufferFormat(sourceWidth, sourceHeight)
            }
        }
        val render = RenderCallback { _, buffers, fmt ->
            if (released) return@RenderCallback
            synchronized(lock) {
                val bb = bytes ?: return@RenderCallback
                val bmp = bitmap ?: return@RenderCallback
                val src = buffers[0]
                src.rewind()
                src.get(bb, 0, minOf(bb.size, src.remaining()))
                if (bmp.installPixels(bmp.imageInfo, bb, fmt.width * 4)) frame.value = bmp.asComposeImageBitmap()
            }
        }
        mp.videoSurface().set(factory.videoSurfaces().newVideoSurface(format, render, true))
    }

    fun release() {
        released = true
        synchronized(lock) { frame.value = null }
        runCatching { mp.controls().stop() }
        runCatching { mp.release() }
        runCatching { factory.release() }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun PlayerScreen(start: PlayRequest, mini: Boolean = false) {
    val nav = LocalNav.current
    val window = LocalWindowState.current
    if (!Vlc.available) return NoVlc { PlayerHost.close() }

    var req by remember { mutableStateOf(start) }
    // Si cambias el estilo de los subtítulos, se prepara el reproductor de nuevo y sigue donde estaba
    var styleKey by remember { mutableStateOf(Store.subStyleKey) }
    var resumeAt by remember { mutableLongStateOf(start.startMs) }
    // «¿Seguir viendo?»: mientras se pregunta no se abre el vídeo (0 = no se pregunta)
    var askAt by remember { mutableLongStateOf(if (!start.isLive && start.askResume && start.startMs > 5_000) start.startMs else 0L) }
    var tracksFor by remember { mutableStateOf<String?>(null) }
    var pendingSubTrack by remember { mutableStateOf<Int?>(null) }
    var styleDirty by remember { mutableStateOf(false) }
    var pendingSeek by remember { mutableLongStateOf(0L) }
    val video = remember(styleKey) { VlcVideo() }
    val scope = rememberCoroutineScope()

    var playing by remember { mutableStateOf(true) }
    var time by remember { mutableLongStateOf(0L) }
    var length by remember { mutableLongStateOf(0L) }
    var buffering by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    // Directo: se está reintentando un canal cortado (aviso discreto "Reconectando…")
    var reconnecting by remember { mutableStateOf(false) }
    var triedAlt by remember { mutableStateOf(false) }
    var retries by remember { mutableIntStateOf(0) }
    // Último canal visto, para el salto rápido (canal anterior)
    var prevIndex by remember { mutableIntStateOf(-1) }
    var ended by remember { mutableStateOf(false) }
    var volume by remember { mutableIntStateOf(Store.volume) }
    var lastMove by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var menu by remember { mutableStateOf<String?>(null) } // "all" (ruedita) o una opción concreta
    var speed by remember { mutableFloatStateOf(if (req.isLive) 1f else Store.speedOf(req.parent ?: req.key)) }
    // La próxima vez, esta serie (o esta película) se abre a la misma velocidad
    LaunchedEffect(speed) { if (!req.isLive && speed != Store.speedOf(req.parent ?: req.key)) Store.setSpeedOf(req.parent ?: req.key, speed) }
    var format by remember { mutableIntStateOf(0) } // 0 ajustar, 1 rellenar, 2 estirar
    var toast by remember { mutableStateOf<String?>(null) }
    var countdown by remember { mutableStateOf<Int?>(null) }
    var nextTotal by remember { mutableIntStateOf(8) }  // segundos iniciales de la cuenta atrás (para la barra)
    // Si descartas el aviso anticipado (30 s antes), no vuelve hasta el final del capítulo
    var earlyCancelled by remember(req.key) { mutableStateOf(false) }
    // Selector de capítulos abierto (series)
    var epListOpen by remember { mutableStateOf(false) }

    fun saveProgress(notify: Boolean = false) {
        val r = req
        if (r.isLive || length <= 0 || time < 5000) return
        Store.saveProgress(Progress(r.key, r.title, r.image, r.url, time, length, System.currentTimeMillis(), r.parent), notify)
        // Mientras ves algo, el punto por donde vas se sube cada minuto para seguir en otro aparato
        val now = System.currentTimeMillis()
        if (notify || now - PlayerHost.lastPush > 60_000) {
            PlayerHost.lastPush = now
            com.noirplus.desktop.data.Sync.request(500)
        }
    }

    var loadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Número de canal que se está tecleando
    var typed by remember { mutableStateOf("") }
    // Intro de la serie: se aprende de lo que saltas tú, y luego se ofrece en el resto de capítulos
    var introTick by remember { mutableIntStateOf(0) }
    val intro = remember(req.parent, introTick) { req.parent?.takeIf { !req.isLive }?.let { Store.introOf(it) } }
    var introDone by remember(req.key) { mutableStateOf(false) }
    var jumpFrom by remember(req.key) { mutableLongStateOf(-1L) }
    var jumpTo by remember(req.key) { mutableLongStateOf(0L) }
    var jumpAt by remember(req.key) { mutableLongStateOf(0L) }
    /** Un salto hecho por ti (los seguidos cuentan como uno solo). */
    fun noteJump(delta: Long? = null, target: Long? = null) {
        if (req.isLive || req.parent == null) return
        val now = System.currentTimeMillis()
        val chained = jumpFrom >= 0 && now - jumpAt < 8_000
        val here = if (chained) maxOf(time, jumpTo) else time
        if (!chained) jumpFrom = time
        jumpTo = target ?: (here + (delta ?: 0))
        jumpAt = now
    }
    LaunchedEffect(jumpAt) {
        if (jumpAt == 0L) return@LaunchedEffect
        val parent = req.parent ?: return@LaunchedEffect
        delay(8_000)
        // Un salto de 25 s a 2 min y medio, en los primeros 5 minutos: eso es la intro
        if (jumpFrom in 3_000..300_000 && jumpTo - jumpFrom in 25_000..150_000) { Store.setIntro(parent, jumpFrom, jumpTo); introTick++ }
        jumpFrom = -1
    }

    fun load(r: PlayRequest, wait: Long = 0L) {
        error = null; ended = false; buffering = true; countdown = null; time = 0; length = 0
        // Reserva de vídeo: la normal o la que se haya puesto desde el panel para este aparato
        val mult = when (Store.bufferLevel) { "max" -> 3; "grande" -> 2; else -> 1 }
        val opts = mutableListOf(":http-user-agent=${Http.UA}", ":network-caching=${(if (r.isLive) 3000 else 1500) * mult}")
        com.noirplus.desktop.data.DeviceGate.Qos.begin()
        if (r.startMs > 0) opts += ":start-time=${r.startMs / 1000}"
        // Pasando canales deprisa solo se abre el último
        loadJob?.cancel()
        loadJob = scope.launch(Dispatchers.IO) { if (wait > 0) delay(wait); video.mp.media().play(r.url, *opts.toTypedArray()) }
    }

    fun hasNext() = req.episodes.isNotEmpty() && req.episodeIndex in 0 until req.episodes.lastIndex

    fun playNext() {
        val r = req
        val src = Repo.source ?: return
        val next = r.episodes.getOrNull(r.episodeIndex + 1) ?: return
        saveProgress()
        val nr = r.copy(url = src.episodeUrl(next), title = "${r.seriesName ?: ""} · T${next.season} E${next.number}",
            key = "EP:${next.id}", image = next.image ?: r.image, startMs = 0, episodeIndex = r.episodeIndex + 1)
        req = nr
        load(nr)
    }

    fun zapTo(i: Int) {
        val r = req
        if (!r.isLive || r.channels.isEmpty()) return
        val target = i.mod(r.channels.size)
        if (target == r.channelIndex) return
        prevIndex = r.channelIndex
        val ch = r.channels[target]
        val url = Repo.source?.streamUrl(ch) ?: return
        // Cambio de canal a mano: empieza de cero la recuperación de errores
        triedAlt = false; retries = 0; reconnecting = false
        val nr = r.copy(url = url, title = ch.name, key = ch.key, image = ch.image, channelIndex = target)
        req = nr
        load(nr, 350)
        toast = (r.channelNumbers.getOrNull(target)?.let { "$it  " } ?: "") + ch.name
    }

    fun zap(delta: Int) {
        val r = req
        if (!r.isLive || r.channels.isEmpty()) return
        zapTo(r.channelIndex + delta)
    }

    /** Va al canal con el número tecleado (el del dial, si la lista lo tiene; si no, su puesto). */
    fun goTyped() {
        val n = typed.toIntOrNull(); typed = ""
        if (n == null) return
        val i = if (req.channelNumbers.isNotEmpty()) req.channelNumbers.indexOf(n) else n - 1
        if (i in req.channels.indices) zapTo(i) else toast = "No hay canal $n"
    }
    LaunchedEffect(typed) { if (typed.isNotEmpty()) { delay(1500); goTyped() } }

    // Salta al último canal visto (como el botón "canal anterior" de la tele)
    fun lastChannel() { if (prevIndex in req.channels.indices) zapTo(prevIndex) }

    // Añade/quita el canal que se está viendo de Favoritos
    fun toggleFavChannel() {
        val ch = req.channels.getOrNull(req.channelIndex) ?: return
        Store.toggleFavorite(ch)
        toast = if (Store.isFavorite(ch)) "★ Añadido a Favoritos" else "Quitado de Favoritos"
    }

    // Salta a un capítulo concreto; si ya lo habías empezado, sigue donde lo dejaste
    fun playEpisode(i: Int) {
        val r = req
        val ep = r.episodes.getOrNull(i) ?: return
        epListOpen = false
        if (i == r.episodeIndex && askAt == 0L) return
        saveProgress()
        val src = Repo.source ?: return
        val p = Store.progress("EP:${ep.id}")
        val saved = if (p != null && p.position in 5_000..(p.duration - 5_000).coerceAtLeast(5_000L)) p.position else 0L
        val nr = r.copy(url = src.episodeUrl(ep), title = "${r.seriesName ?: ""} · T${ep.season} E${ep.number}",
            key = "EP:${ep.id}", image = ep.image ?: r.image, startMs = saved, episodeIndex = i, askResume = false)
        req = nr
        askAt = 0L
        resumeAt = saved
        pendingSeek = if (saved > 5_000) saved else 0L
        load(nr)
        toast = "T${ep.season} E${ep.number}"
    }

    DisposableEffect(Unit) {
        PlayerHost.beforeExit = { saveProgress(notify = true) }
        onDispose { PlayerHost.beforeExit = null }
    }

    fun exit() {
        saveProgress(notify = true)
        com.noirplus.desktop.WinScreen.exitFull()
        PlayerHost.close()
    }

    // Mientras se ve algo no se mide la velocidad de los canales (no se abre una segunda conexión)
    DisposableEffect(Unit) {
        LiveSpeed.paused = true
        onDispose { LiveSpeed.paused = false }
    }
    DisposableEffect(video) {
        var firstPlay = true
        video.mp.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer: MediaPlayer) {
                buffering = false; playing = true; reconnecting = false
                // La velocidad recordada (VLC no deja cambiarla desde su propio aviso)
                if (speed != 1f && !req.isLive) Thread { runCatching { Thread.sleep(300); mediaPlayer.controls().setRate(speed) } }.start()
                com.noirplus.desktop.data.DeviceGate.Qos.ready()
                // Idioma de audio y subtítulos que elegiste la última vez en esta serie
                val r = req
                if (!r.isLive && r.parent != null && tracksFor != r.url) {
                    tracksFor = r.url
                    Store.seriesTracks(r.parent)?.let { (a, t) ->
                        Thread {
                            runCatching {
                                Thread.sleep(800)
                                if (a != null) mediaPlayer.audio().trackDescriptions().firstOrNull { it.description() == a }?.let { mediaPlayer.audio().setTrack(it.id()) }
                                if (t == "off") mediaPlayer.subpictures().setTrack(-1)
                                else if (t != null) mediaPlayer.subpictures().trackDescriptions().firstOrNull { it.description() == t }?.let { mediaPlayer.subpictures().setTrack(it.id()) }
                            }
                        }.start()
                    }
                }
                if (firstPlay) {
                    firstPlay = false
                    val track = pendingSubTrack
                    pendingSubTrack = null
                    val seekTo = resumeAt
                    Thread {
                        runCatching {
                            // Volver al punto exacto (algunos servidores ignoran el inicio pedido al abrir)
                            if (seekTo > 5_000 && mediaPlayer.status().time() < seekTo - 3_000) mediaPlayer.controls().setTime(seekTo)
                            if (track != null) mediaPlayer.subpictures().setTrack(track)
                            if (Store.subDelayMs != 0) mediaPlayer.subpictures().setDelay(Store.subDelayMs * 1000L)
                        }
                    }.start()
                }
            }
            override fun paused(mediaPlayer: MediaPlayer) { playing = false }
            override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) {
                // Un parón a cargar con el vídeo ya en marcha cuenta como corte (para el panel)
                if (newCache < 100f && !buffering && playing) com.noirplus.desktop.data.DeviceGate.Qos.stall()
                buffering = newCache < 100f
            }
            override fun finished(mediaPlayer: MediaPlayer) { ended = true }
            override fun error(mediaPlayer: MediaPlayer) {
                com.noirplus.desktop.data.DeviceGate.Qos.error(if (req.isLive) "VLC directo" else "VLC")
                // Directo: recuperar un canal caído sin dar error de golpe.
                if (req.isLive) {
                    val src = Repo.source
                    // 1) Siguiente calidad del mismo canal
                    val alts = LiveIndex.alternatives(req.key)
                    val pos = alts.indexOfFirst { src?.streamUrl(it) == req.url }
                    val u = alts.getOrNull(pos + 1)?.let { src?.streamUrl(it) }
                    if (u != null && pos >= 0) {
                        reconnecting = true
                        scope.launch { val nr = req.copy(url = u); req = nr; load(nr) }
                        return
                    }
                    // 2) Cambiar de formato HLS<->TS una vez
                    val cur = req.url
                    if (!triedAlt && (cur.endsWith(".m3u8") || cur.endsWith(".ts"))) {
                        triedAlt = true
                        reconnecting = true
                        val swapped = if (cur.endsWith(".m3u8")) cur.removeSuffix(".m3u8") + ".ts" else cur.removeSuffix(".ts") + ".m3u8"
                        scope.launch { val nr = req.copy(url = swapped); req = nr; load(nr) }
                        return
                    }
                    // 3) Corte pasajero: hasta 3 reintentos silenciosos con espera creciente
                    if (retries < 3) {
                        retries += 1
                        reconnecting = true
                        scope.launch { delay(1200L * retries); load(req) }
                        return
                    }
                }
                reconnecting = false
                error = if (req.isLive) "No se pudo abrir el canal. Prueba a cambiar el formato de directo en Ajustes."
                else "No se pudo reproducir este contenido."
            }
        })
        video.mp.audio().setVolume(volume)
        if (askAt == 0L) {
            if (!req.isLive && resumeAt > 5_000) pendingSeek = resumeAt
            load(req.copy(startMs = resumeAt))
        } else buffering = false
        onDispose {
            Thread { video.release() }.start()
        }
    }

    // Si entras directo a un capítulo (p. ej. desde «Continuar viendo») sin la lista de episodios, se carga sola
    LaunchedEffect(req.key) {
        val r = req
        if (r.episodes.isNotEmpty() || r.isLive || r.parent == null || !r.key.startsWith("EP:")) return@LaunchedEffect
        val src = Repo.source ?: return@LaunchedEffect
        val loaded = kotlinx.coroutines.withContext(Dispatchers.IO) {
            val serie = runCatching { src.all(com.noirplus.desktop.data.Kind.SERIES) }.getOrNull()?.firstOrNull { it.key == r.parent }
            serie?.let { s -> runCatching { src.seriesDetails(s) }.getOrNull()?.let { s.name to it.seasons.values.flatten() } }
        } ?: return@LaunchedEffect
        val (sName, list) = loaded
        if (list.isNotEmpty() && req.key == r.key && req.episodes.isEmpty()) {
            req = req.copy(episodes = list, episodeIndex = list.indexOfFirst { "EP:${it.id}" == r.key }, seriesName = req.seriesName ?: sName)
        }
    }

    // Subtítulos en el centro o arriba: al conocer la altura del vídeo, se colocan bien (una sola vez)
    val vh = video.height.value
    LaunchedEffect(vh) {
        if (vh > 0 && Store.subPos != 0 && Vlc.lastHeight != vh) {
            Vlc.lastHeight = vh
            delay(300)
            resumeAt = if (req.isLive) 0 else time
            pendingSubTrack = runCatching { video.mp.subpictures().track() }.getOrNull()
            styleKey = Store.subStyleKey + "|h$vh"
        } else if (vh > 0) Vlc.lastHeight = vh
    }

    // Al cerrar el panel con cambios de estilo: se aplica una vez, en el mismo punto y con la misma pista
    LaunchedEffect(menu) {
        if (menu == null && styleDirty) {
            styleDirty = false
            if (Store.subStyleKey != styleKey.substringBefore("|h").let { it }) {
                resumeAt = if (req.isLive) 0 else time
                pendingSubTrack = runCatching { video.mp.subpictures().track() }.getOrNull()
                styleKey = Store.subStyleKey
            }
        }
    }

    // Reloj del reproductor. Va ligado al reproductor actual: si se reprepara (estilo de subtítulos),
    // no sigue leyendo del anterior ya cerrado (eso podía cerrar la app).
    LaunchedEffect(video) {
        var n = 0
        var tries = 0
        while (true) {
            delay(250)
            runCatching {
                time = video.mp.status().time()
                length = video.mp.status().length().takeIf { it > 0 } ?: (video.mp.media().info()?.duration() ?: 0L)
            }
            // Volver al punto donde estaba tras preparar de nuevo el reproductor (reintenta hasta que el vídeo lo permite)
            val target = pendingSeek
            if (target > 0) {
                if (time >= target - 3_000) pendingSeek = 0
                else if (length > 0 && n % 4 == 0 && tries < 20) {
                    tries++
                    runCatching { video.mp.controls().setTime(target) }
                } else if (tries >= 20) pendingSeek = 0
            }
            // Visto al 95% = terminado (señal para "Recomendados para ti")
            if (length > 0 && time > length * 0.95 && !req.isLive) Store.markWatched(req.parent ?: req.key)
            // Aviso de siguiente capítulo ~30 s antes del final, para no quedarse en los créditos
            if (length > 0 && time >= length - 30_000 && hasNext() && !req.isLive && countdown == null && !earlyCancelled) {
                Store.markWatched(req.parent ?: req.key)
                nextTotal = 8; countdown = 8
            }
            // Si vuelves atrás en el vídeo (o acaba de cambiar de capítulo), la cuenta se para
            else if (countdown != null && !ended && (length <= 0 || time < length - 35_000)) countdown = null
            if (++n % 20 == 0) saveProgress()
        }
    }
    LaunchedEffect(toast) { if (toast != null) { delay(2200); toast = null } }

    // Al acabar del todo: marcar visto y, si hay siguiente, mostrar el aviso (aunque se descartara el anticipado)
    LaunchedEffect(ended) {
        if (!ended) return@LaunchedEffect
        if (req.isLive) return@LaunchedEffect
        Store.markWatched(req.parent ?: req.key)
        Store.removeProgress(req.key)
        if (hasNext()) { if (countdown == null) { nextTotal = 8; countdown = 8 } } else exit()
    }

    // Driver de la cuenta atrás del siguiente capítulo (sirve al aviso anticipado y al del final)
    fun cancelNext() {
        countdown = null; earlyCancelled = true
        // Con el capítulo ya terminado no queda nada que ver: se vuelve a la ficha
        if (ended) exit()
    }
    LaunchedEffect(countdown != null) {
        if (countdown == null) return@LaunchedEffect
        while (true) { delay(1000); val c = countdown ?: return@LaunchedEffect; countdown = c - 1; if (c <= 1) break }   // cancelado mientras tanto: no se pasa
        if (countdown == 0) { countdown = null; playNext() }
    }

    fun togglePause() { scope.launch(Dispatchers.IO) { video.mp.controls().pause() } }
    fun seekBy(ms: Long) { if (!req.isLive) noteJump(delta = ms); if (!req.isLive) scope.launch(Dispatchers.IO) { video.mp.controls().skipTime(ms) }; toast = if (ms > 0) "+${ms / 1000} s" else "${ms / 1000} s" }
    val introShown = intro != null && !introDone && askAt == 0L && countdown == null && length > 0 && time >= intro.first - 5_000 && time < intro.second - 8_000
    fun skipIntro() {
        val (a, b) = intro ?: return
        introDone = true
        // Dentro de la intro, a su final; si empieza un poco más tarde, se salta lo que dura
        val to = (if (time >= a) b else time + (b - a)).coerceAtMost((length - 5_000).coerceAtLeast(0))
        scope.launch(Dispatchers.IO) { video.mp.controls().setTime(to) }
    }
    fun setVol(v: Int) { volume = v.coerceIn(0, 150); video.mp.audio().setVolume(volume); Store.volume = volume; toast = "Volumen $volume%" }
    fun toggleFull() {
        com.noirplus.desktop.WinScreen.toggle()
    }

    fun answer(fromStart: Boolean) {
        if (fromStart) resumeAt = 0L
        askAt = 0L
        if (!req.isLive && resumeAt > 5_000) pendingSeek = resumeAt
        load(req.copy(startMs = resumeAt))
    }

    KeyHandler { e ->
        if (e.type != KeyEventType.KeyDown) return@KeyHandler false
        if (mini) return@KeyHandler false // minimizado: el teclado es para navegar por la app
        if (epListOpen) {
            if (e.key == Key.Escape || e.key == Key.Backspace || e.key == Key.E) epListOpen = false
            return@KeyHandler true
        }
        if (askAt > 0) {
            when (e.key) {
                Key.Enter, Key.NumPadEnter, Key.Spacebar -> answer(false)
                Key.E -> if (req.episodes.isNotEmpty()) epListOpen = true
                Key.Escape, Key.Backspace -> exit()
                else -> {}
            }
            return@KeyHandler true
        }
        // «A continuación»: Intro (tecla) la pone ya y Esc la cancela (sin salir del vídeo)
        if (countdown != null) when (e.key) {
            Key.Enter, Key.NumPadEnter -> { countdown = null; playNext(); return@KeyHandler true }
            Key.Escape, Key.Backspace -> { cancelNext(); return@KeyHandler true }
            else -> {}
        }
        // Número de canal con el teclado
        if (req.isLive && req.channels.isNotEmpty()) {
            val d = e.utf16CodePoint.toChar()
            if (d in '0'..'9') { typed = (typed + d).takeLast(4); return@KeyHandler true }
            if (typed.isNotEmpty()) when (e.key) {
                Key.Enter, Key.NumPadEnter -> { goTyped(); return@KeyHandler true }
                Key.Backspace -> { typed = typed.dropLast(1); return@KeyHandler true }
                Key.Escape -> { typed = ""; return@KeyHandler true }
                else -> {}
            }
        }
        lastMove = System.currentTimeMillis()
        when (e.key) {
            Key.I -> { if (introShown) skipIntro(); true }
            Key.Spacebar, Key.K -> { togglePause(); true }
            Key.DirectionRight -> { if (req.isLive) zap(1) else seekBy(10_000); true }
            Key.DirectionLeft -> { if (req.isLive) zap(-1) else seekBy(-10_000); true }
            Key.PageUp -> { zap(-1); true }
            Key.PageDown -> { zap(1); true }
            Key.L -> { if (req.isLive) lastChannel(); true }
            Key.B -> { if (req.isLive) toggleFavChannel(); true }
            Key.DirectionUp -> { setVol(volume + 5); true }
            Key.DirectionDown -> { setVol(volume - 5); true }
            Key.F, Key.F11 -> { toggleFull(); true }
            Key.M -> { video.mp.audio().setMute(!video.mp.audio().isMute); toast = if (video.mp.audio().isMute) "Silencio" else "Sonido"; true }
            Key.A -> { menu = if (menu == "av") null else "av"; true }
            Key.S -> { menu = if (menu == "subopts") null else "subopts"; true }
            Key.O -> { menu = if (menu == "all") null else "all"; true }
            Key.N -> { if (hasNext()) playNext(); true }
            Key.E -> { if (req.episodes.isNotEmpty()) epListOpen = true; true }
            Key.Escape, Key.Backspace -> {
                when {
                    menu != null -> menu = null
                    com.noirplus.desktop.WinScreen.full -> com.noirplus.desktop.WinScreen.exitFull()
                    else -> exit()
                }
                true
            }
            else -> false
        }
    }

    val now by produceState(System.currentTimeMillis()) { while (true) { delay(300); value = System.currentTimeMillis() } }
    val showControls = menu != null || !playing || error != null || now - lastMove < 3000

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPointerEvent(PointerEventType.Move) { lastMove = System.currentTimeMillis() }
            .pointerHoverIcon(if (showControls || mini) PointerIcon.Default else PointerIcon(java.awt.Toolkit.getDefaultToolkit()
                .createCustomCursor(java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(0, 0), "none"))),
    ) {
        video.frame.value?.let { img ->
            VideoFrame(video, img, format, Modifier.fillMaxSize()
                .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {
                    when {
                        mini -> PlayerHost.mini = false
                        menu != null -> menu = null
                        else -> togglePause()
                    }
                })
        }
        if (buffering && error == null && !reconnecting) Loading()
        if (reconnecting && error == null) {
            Row(
                Modifier.align(Alignment.TopCenter).padding(top = 22.dp)
                    .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(14.dp), color = Color(0xFFE8B04F), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Reconectando…", color = Color.White, fontSize = 13.sp)
            }
        }
        error?.let {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(it, color = Col.Text, fontSize = 16.sp)
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NButton("Reintentar", primary = true) { triedAlt = false; retries = 0; reconnecting = false; load(req) }
                    NButton("Volver") { exit() }
                }
            }
        }

        if (mini) {
            // Minimizado: controles pequeños al pasar el ratón (ampliar, pausa, cerrar)
            val hs = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val hov by hs.collectIsHoveredAsState()
            Box(Modifier.fillMaxSize().hoverable(hs)) {
                if (hov) Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RoundIcon(Icons.Filled.OpenInFull, "Ampliar") { PlayerHost.mini = false }
                    RoundIcon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Pausa") { togglePause() }
                    RoundIcon(Icons.Filled.Close, "Cerrar") { exit() }
                }
                if (!req.isLive && length > 0) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f))) {
                    Box(Modifier.fillMaxWidth((time.toFloat() / length).coerceIn(0f, 1f)).fillMaxHeight().background(Color.White))
                }
            }
            return@Box
        }
        AnimatedVisibility(showControls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                // Arriba: volver + título
                Row(
                    Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") { exit() }
                    Spacer(Modifier.width(8.dp))
                    // Minimizar: el vídeo sigue en una esquina mientras navegas por la app
                    RoundIcon(Icons.Filled.PictureInPictureAlt, "Minimizar") {
                        menu = null
                        com.noirplus.desktop.WinScreen.exitFull()
                        PlayerHost.mini = true
                    }
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(req.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (req.isLive) Text("EN DIRECTO  ·  ← → o su número: cambiar de canal  ·  L último canal  ·  B favorito", color = Col.Sub, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                // Abajo: barra de tiempo y botones
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                        .padding(start = 28.dp, end = 28.dp, top = 40.dp, bottom = 18.dp),
                ) {
                    if (!req.isLive && length > 0) {
                        var dragging by remember { mutableStateOf<Float?>(null) }
                        Slider(
                            value = dragging ?: (time.toFloat() / length).coerceIn(0f, 1f),
                            onValueChange = { dragging = it; lastMove = System.currentTimeMillis() },
                            onValueChangeFinished = {
                                dragging?.let { f -> noteJump(target = (f * length).toLong()); scope.launch(Dispatchers.IO) { video.mp.controls().setTime((f * length).toLong()) } }
                                dragging = null
                            },
                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.25f)),
                        )
                        Row(Modifier.fillMaxWidth()) {
                            Text(fmtTime(((dragging ?: -1f).takeIf { it >= 0 }?.times(length)?.toLong()) ?: time), color = Col.Text, fontSize = 13.sp)
                            Spacer(Modifier.weight(1f))
                            Text("-" + fmtTime(length - time), color = Col.Sub, fontSize = 13.sp)
                        }
                    }
                    if (req.isLive) LiveNow(req)
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!req.isLive) RoundIcon(Icons.Filled.Replay10, "−10 s") { seekBy(-10_000) }
                        else RoundIcon(Icons.Filled.SkipPrevious, "Canal anterior") { zap(-1) }
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.size(56.dp).clip(CircleShape).background(Color.White).clickable { togglePause() }
                            .pointerHoverIcon(PointerIcon.Hand), contentAlignment = Alignment.Center) {
                            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(34.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        if (!req.isLive) RoundIcon(Icons.Filled.Forward10, "+10 s") { seekBy(10_000) }
                        else RoundIcon(Icons.Filled.SkipNext, "Canal siguiente") { zap(1) }
                        if (req.isLive) {
                            val favTick = Store.changes.intValue
                            val curCh = req.channels.getOrNull(req.channelIndex)
                            val isFav = remember(favTick, req.key) { curCh != null && Store.isFavorite(curCh) }
                            Spacer(Modifier.width(10.dp))
                            RoundIcon(if (isFav) Icons.Filled.Star else Icons.Filled.StarBorder,
                                if (isFav) "Quitar de Favoritos (B)" else "Añadir a Favoritos (B)") { toggleFavChannel() }
                            if (prevIndex in req.channels.indices) {
                                Spacer(Modifier.width(10.dp))
                                RoundIcon(Icons.Filled.History, "Último canal (L)") { lastChannel() }
                            }
                        }
                        if (hasNext()) { Spacer(Modifier.width(10.dp)); RoundIcon(Icons.Filled.SkipNext, "Siguiente episodio") { playNext() } }
                        if (req.episodes.isNotEmpty()) { Spacer(Modifier.width(10.dp)); RoundIcon(Icons.Filled.FormatListNumbered, "Capítulos (E)") { epListOpen = true } }
                        Spacer(Modifier.weight(1f))
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = Col.Sub, modifier = Modifier.size(20.dp))
                        Slider(volume.toFloat(), { setVol(it.toInt()) }, valueRange = 0f..150f, modifier = Modifier.width(140.dp).padding(horizontal = 8.dp),
                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.25f)))
                        // Botones elegidos en Ajustes; lo demás va dentro de la ruedita (nunca en los dos sitios)
                        val changes = Store.changes.intValue
                        val quick = remember(changes) { QuickOptions.map { it.first }.filter { Store.quick(it) } }
                        quick.filter { !(it == "cc" && "audio" in quick) }.forEach { k ->
                            when (k) {
                                // Audio y subtítulos van juntos en un solo botón y un solo panel
                                "audio" -> RoundIcon(Icons.Filled.ClosedCaption, "Audio y subtítulos (A)") { menu = if (menu == "av") null else "av" }
                                "cc" -> if ("audio" !in quick) RoundIcon(Icons.Filled.ClosedCaption, "Audio y subtítulos (A)") { menu = if (menu == "av") null else "av" }
                                "subopts" -> RoundIcon(Icons.Filled.Subtitles, "Opciones de subtítulos (S)") { menu = if (menu == "subopts") null else "subopts" }
                                "speed" -> RoundIcon(Icons.Filled.Speed, "Velocidad") { menu = if (menu == "speed") null else "speed" }
                                "format" -> RoundIcon(Icons.Filled.AspectRatio, "Formato de imagen") {
                                    format = (format + 1) % 3
                                    toast = FormatNames[format]
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        // Sin botón de pantalla completa: sigue disponible con la tecla F
                        if (quick.size < QuickOptions.size) {
                            RoundIcon(Icons.Filled.Settings, "Opciones (O)") { menu = if (menu == "all") null else "all" }
                        }
                    }
                }
                menu?.let { m ->
                    OptionsPanel(m, video, req.parent.takeIf { !req.isLive }, speed, { speed = it; video.mp.controls().setRate(it) }, format, { format = it },
                        // Los cambios de estilo se aplican al cerrar el panel (una sola vez, no con cada toque)
                        onStyle = { styleDirty = true },
                        // Por encima de la barra de tiempo y de los botones (antes se montaba encima)
                        Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = if (!req.isLive && length > 0) 170.dp else 110.dp, top = 90.dp))
                }
            }
        }

        if (introShown && !epListOpen && menu == null) Box(
            Modifier.align(Alignment.BottomEnd).padding(end = 36.dp, bottom = if (showControls) 190.dp else 60.dp)
                .clip(RoundedCornerShape(10.dp)).background(Color.White).clickable { skipIntro() }.pointerHoverIcon(PointerIcon.Hand)
                .padding(horizontal = 22.dp, vertical = 12.dp),
        ) { Text("Saltar intro", color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        if (typed.isNotEmpty()) {
            val i = typed.toIntOrNull()?.let { n -> if (req.channelNumbers.isNotEmpty()) req.channelNumbers.indexOf(n) else n - 1 } ?: -1
            Column(Modifier.align(Alignment.TopEnd).padding(36.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.75f))
                .padding(horizontal = 22.dp, vertical = 12.dp), horizontalAlignment = Alignment.End) {
                Text(typed, color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold)
                req.channels.getOrNull(i)?.let { Text(it.name, color = Col.Sub, fontSize = 14.sp, maxLines = 1) }
            }
        }
        toast?.let {
            Text(it, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 90.dp).clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 18.dp, vertical = 8.dp))
        }
        if (askAt > 0) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
            Column(
                Modifier.align(Alignment.Center).clip(RoundedCornerShape(16.dp)).background(Col.Surface2).padding(26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("¿Seguir viendo?", color = Col.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(req.title, color = Col.Sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp, bottom = 18.dp).widthIn(max = 420.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NButton("▶  Continuar desde ${fmtTime(askAt)}", primary = true) { answer(false) }
                    NButton("Desde el principio") { answer(true) }
                    if (req.episodes.isNotEmpty()) NButton("Otros capítulos") { epListOpen = true }
                }
            }
        }
        if (epListOpen && req.episodes.isNotEmpty()) {
            val gold = Color(0xFFE8B04F)
            val changes = Store.changes.intValue
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight().background(Color.Black.copy(alpha = 0.5f))
                    .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { epListOpen = false })
                Column(
                    Modifier.width(470.dp).fillMaxHeight().background(Col.Surface2).padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 22.dp),
                ) {
                    Text("Capítulos", color = Col.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    req.seriesName?.let {
                        Text(it, color = Col.Sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        req.episodes.forEachIndexed { i, ep ->
                            val cur = i == req.episodeIndex
                            val prog = remember(changes, ep.id) { Store.progress("EP:${ep.id}") }
                            val frac = prog?.takeIf { it.duration > 0 }?.fraction ?: 0f
                            val hs = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            val hov by hs.collectIsHoveredAsState()
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(if (cur) Color.White.copy(alpha = 0.14f) else if (hov) Color.White.copy(alpha = 0.07f) else Color.Transparent)
                                    .hoverable(hs).clickable { playEpisode(i) }.pointerHoverIcon(PointerIcon.Hand)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("T${ep.season} E${ep.number}", color = gold, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(64.dp))
                                    Text(ep.title.ifBlank { "Episodio ${ep.number}" }, color = Col.Text, fontSize = 14.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    if (cur) Text("● Viendo", color = gold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
                                    else if (frac >= 0.95f) Text("Visto", color = Col.Sub, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp))
                                }
                                if (frac in 0.02f..0.95f) {
                                    Box(Modifier.fillMaxWidth().padding(top = 7.dp).height(3.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.18f))) {
                                        Box(Modifier.fillMaxWidth(frac).height(3.dp).clip(RoundedCornerShape(50)).background(gold))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        countdown?.let { s ->
            val next = req.episodes.getOrNull(req.episodeIndex + 1)
            val fill by animateFloatAsState(if (nextTotal > 0) (1f - s.toFloat() / nextTotal).coerceIn(0f, 1f) else 0f,
                tween(1000, easing = LinearEasing), label = "nextfill")
            Row(
                Modifier.align(Alignment.BottomEnd).padding(36.dp).widthIn(max = 520.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Color(0xF0121216)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(Modifier.size(148.dp, 84.dp).clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.06f))) {
                    coil3.compose.AsyncImage(next?.image ?: req.image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f)) {
                    Text("A CONTINUACIÓN · ${s}s", color = Col.Sub, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                    Text(next?.let { "T${it.season} E${it.number}  ${it.title}" } ?: "Siguiente episodio", color = Color.White,
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        lineHeight = 20.sp, modifier = Modifier.padding(top = 3.dp, bottom = 12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        // "Ver ahora" con barra que se va llenando
                        Box(
                            Modifier.height(42.dp).width(178.dp).clip(RoundedCornerShape(9.dp))
                                .background(Color.White.copy(alpha = 0.16f)).pointerHoverIcon(PointerIcon.Hand)
                                .clickable { countdown = null; playNext() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(fill).align(Alignment.CenterStart)
                                .clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.26f)))
                            Text("▶  Ver ahora", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        // Descartar: no vuelve hasta que el capítulo termine del todo
                        Box(
                            Modifier.height(42.dp).width(132.dp).clip(RoundedCornerShape(9.dp))
                                .background(Color.White.copy(alpha = 0.10f)).pointerHoverIcon(PointerIcon.Hand)
                                .clickable { cancelNext() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Cancelar", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/** Lo que echan ahora (con lo que lleva) y lo siguiente en el canal que se está viendo. */
@Composable
private fun LiveNow(req: PlayRequest) {
    LaunchedEffect(Unit) { Epg.ensure() }
    val v = Epg.version.intValue
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(20_000); value = System.currentTimeMillis() } }
    val guide = remember(req.key, v) {
        LiveIndex.current?.channelOf(req.key)?.let { Epg.of(it, req.channelNumbers.getOrNull(req.channelIndex)?.let { n -> MovistarDial.names(n) } ?: emptyList()) }
    } ?: return
    val cur = guide.at(now)
    val next = guide.next(now)
    if (cur == null && next == null) return
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        if (cur != null) {
            Text(cur.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(hhmm(cur.start), color = Col.Sub, fontSize = 12.sp)
                Box(Modifier.padding(horizontal = 10.dp).width(240.dp).height(3.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.22f))) {
                    Box(Modifier.fillMaxWidth(cur.progress(now)).fillMaxHeight().background(Color.White))
                }
                Text(hhmm(cur.end), color = Col.Sub, fontSize = 12.sp)
            }
        }
        if (next != null) Text("Después  ${hhmm(next.start)}  ${next.title}", color = Col.Sub, fontSize = 13.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, desc: String, onClick: () -> Unit) {
    TooltipArea(desc) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable { onClick() }
            .pointerHoverIcon(PointerIcon.Hand), contentAlignment = Alignment.Center) {
            Icon(icon, desc, tint = Color.White, modifier = Modifier.size(24.dp))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TooltipArea(text: String, content: @Composable () -> Unit) {
    androidx.compose.foundation.TooltipArea(
        tooltip = {
            Text(text, color = Color.Black, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp))
                .background(Color.White).padding(horizontal = 8.dp, vertical = 4.dp))
        },
        delayMillis = 500,
        content = content,
    )
}

/** Opciones que pueden ir como botón en pantalla o dentro de la ruedita. */
val QuickOptions = listOf(
    "audio" to "Audio (idioma)",
    "cc" to "Subtítulos (elegir pista)",
    "subopts" to "Opciones de subtítulos",
    "speed" to "Velocidad",
    "format" to "Formato de imagen",
)

val FormatNames = listOf("Ajustar", "Rellenar", "Estirar")

/**
 * Panel de opciones. Desde la ruedita ("all"): solo lo que no es botón, en secciones que se despliegan.
 * Desde un botón: directamente esa opción.
 */
@Composable
private fun OptionsPanel(
    sec: String, video: VlcVideo, parent: String?, speed: Float, onSpeed: (Float) -> Unit, format: Int, onFormat: (Int) -> Unit,
    onStyle: () -> Unit, modifier: Modifier,
) {
    val all = sec == "all"
    val changes = Store.changes.intValue
    val expanded = remember(sec) { mutableStateMapOf<String, Boolean>() }
    val keys = remember(sec, changes) {
        when {
            all -> QuickOptions.filter { !Store.quick(it.first) }
            sec == "av" -> QuickOptions.filter { it.first == "audio" || it.first == "cc" }
            else -> QuickOptions.filter { it.first == sec }
        }
    }
    Column(
        modifier.width(if (sec == "subopts" || sec == "all") 440.dp else 340.dp).heightIn(max = 520.dp)
            .clip(RoundedCornerShape(16.dp)).background(Color(0x99161618))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
            .verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(if (all) "Opciones" else if (sec == "av") "Audio y subtítulos" else keys.firstOrNull()?.second ?: "", color = Col.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
        if (keys.isEmpty()) Text("Todo está como botón en pantalla. Puedes cambiarlo en Ajustes.", color = Col.Sub, fontSize = 13.sp,
            modifier = Modifier.padding(8.dp))
        keys.forEach { (k, label) ->
            val open = !all || expanded[k] == true
            if (all) SectionHeader(label, open) { expanded[k] = !open }
            if (sec == "av") Text(if (k == "audio") "Audio" else "Subtítulos", color = Col.Sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 8.dp, top = if (k == "cc") 8.dp else 0.dp))
            if (open) Column(Modifier.padding(start = if (all) 6.dp else 0.dp, bottom = 4.dp)) {
                when (k) {
                    "audio" -> Tracks(video, audio = true) { d -> parent?.let { Store.setSeriesTrack(it, audio = d) } }
                    "cc" -> Tracks(video, audio = false) { d -> parent?.let { Store.setSeriesTrack(it, text = d) } }
                    "subopts" -> SubOptions(video, onStyle)
                    "speed" -> Stepper(String.format(java.util.Locale("es", "ES"), "%.2f×", speed),
                        { onSpeed(((speed * 20).roundToInt() - 1).coerceAtLeast(10) / 20f) },
                        { onSpeed(((speed * 20).roundToInt() + 1).coerceAtMost(40) / 20f) })
                    "format" -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(4.dp)) {
                        FormatNames.forEachIndexed { i, n -> Chip(n, i == format) { onFormat(i) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(label: String, open: Boolean, onClick: () -> Unit) {
    val rot by animateFloatAsState(if (open) 90f else 0f, label = "chev")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.06f))
            .clickable { onClick() }.pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Col.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Text("›", color = Col.Sub, fontSize = 18.sp, modifier = Modifier.graphicsLayer { rotationZ = rot })
    }
}

@Composable
private fun Tracks(video: VlcVideo, audio: Boolean, onPick: (String) -> Unit = {}) {
    var refresh by remember { mutableIntStateOf(0) }
    val tracks: List<TrackDescription> = remember(refresh) {
        runCatching { if (audio) video.mp.audio().trackDescriptions() else video.mp.subpictures().trackDescriptions() }.getOrDefault(emptyList())
    }
    val current = remember(refresh) { runCatching { if (audio) video.mp.audio().track() else video.mp.subpictures().track() }.getOrDefault(-1) }
    if (tracks.isEmpty()) Text("No hay pistas disponibles", color = Col.Sub, fontSize = 13.sp, modifier = Modifier.padding(8.dp))
    tracks.forEach { t ->
        val sel = t.id() == current
        val label = if (t.id() < 0) "Desactivados" else trackLabel(t.description(), t.id())
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (sel) Color.White else Color.Transparent)
            .clickable {
                if (audio) video.mp.audio().setTrack(t.id()) else video.mp.subpictures().setTrack(t.id())
                if (t.id() < 0) { if (!audio) onPick("off") } else onPick(t.description())
                refresh++
            }.pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 10.dp, vertical = 9.dp)) {
            Text(label, color = if (sel) Color.Black else Col.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SubOptions(video: VlcVideo, onStyle: () -> Unit) {
    val ch = Store.changes.intValue
    var delayMs by remember { mutableLongStateOf(runCatching { video.mp.subpictures().delay() / 1000 }.getOrDefault(0L)) }
    Column(Modifier.padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Retardo", color = Col.Text, fontSize = 13.sp, modifier = Modifier.width(90.dp))
            Stepper(String.format("%+.1f s", delayMs / 1000f),
                { delayMs = (delayMs - 100).coerceIn(-5000, 5000); video.mp.subpictures().setDelay(delayMs * 1000) },
                { delayMs = (delayMs + 100).coerceIn(-5000, 5000); video.mp.subpictures().setDelay(delayMs * 1000) })
        }
        SubPreview(ch)
        SubStyleControls(ch, compact = true, onStyle)
        Text("Los cambios se aplican al cerrar este panel.", color = Col.Sub, fontSize = 11.sp)
    }
}

/** Vista previa del estilo elegido (aproximada), para no tener que aplicar cada cambio. */
@Composable
fun SubPreview(ch: Int) {
    if (ch < 0) return
    val family = remember(Store.subFont) {
        when (Store.subFont) {
            "Inter" -> Inter
            "Atkinson Hyperlegible" -> androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.platform.Font("font/atkinson_regular.ttf"))
            else -> runCatching { androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.platform.SystemFont(Store.subFont)) }
                .getOrDefault(androidx.compose.ui.text.font.FontFamily.SansSerif)
        }
    }
    val color = Color.White
    val size = (18f * Store.subScale / 100f).sp
    val shadow = when {
        Store.subBg == 2 -> null
        else -> androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 6f)
    }
    Box(
        Modifier.fillMaxWidth().height(86.dp).clip(RoundedCornerShape(10.dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF5A6470), Color(0xFF2A2F36)))),
        contentAlignment = when (Store.subPos) { 1 -> Alignment.Center; 2 -> Alignment.TopCenter; else -> Alignment.BottomCenter },
    ) {
        Text(
            "Así se verán los subtítulos",
            color = color, fontSize = size, fontFamily = family, fontWeight = FontWeight.Medium,
            style = androidx.compose.ui.text.TextStyle(shadow = shadow),
            modifier = Modifier.padding(10.dp)
                .then(if (Store.subBg == 2) Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp) else Modifier),
        )
    }
}

/** Controles del estilo de subtítulos (en Ajustes y en el reproductor). */
@Composable
fun SubStyleControls(ch: Int, compact: Boolean, onChange: () -> Unit) {
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    @Composable
    fun line(label: String, content: @Composable androidx.compose.foundation.layout.FlowRowScope.() -> Unit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Col.Text, fontSize = 13.sp, modifier = Modifier.width(if (compact) 96.dp else 160.dp))
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f), content = content,
            )
        }
    }
    // key(ch): se vuelve a dibujar todo al cambiar algo, para que se vea marcado al momento
    key(ch) {
    line("Tamaño") {
        listOf(35 to "XXS", 50 to "XS", 70 to "S", 100 to "M", 130 to "L", 160 to "XL").forEach { (v, l) ->
            Chip(l, Store.subScale == v) { Store.subScale = v; onChange() }
        }
    }
    line("Posición") {
        listOf("Abajo", "Centro", "Arriba").forEachIndexed { i, l -> Chip(l, Store.subPos == i) { Store.subPos = i; onChange() } }
    }
    line("Ajuste fino") {
        Stepper("${Store.subMargin}", { Store.subMargin -= 20; onChange() }, { Store.subMargin += 20; onChange() })
    }
    line("Fondo") {
        listOf("Nada", "Sombra", "Caja").forEachIndexed { i, l -> Chip(l, Store.subBg == i) { Store.subBg = i; onChange() } }
    }
    // La letra solo se elige en Ajustes (no en el reproductor)
    if (!compact) line("Letra") {
        SubFonts.forEach { f -> Chip(f, Store.subFont == f) { Store.subFont = f; onChange() } }
    }}
}

@Composable
fun Stepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
        Chip("−", false, onMinus)
        Text(value, color = Col.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 12.dp))
        Chip("+", false, onPlus)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(text, color = if (selected) Color.Black else Col.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        maxLines = 1, softWrap = false,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (selected) Color.White else Color.White.copy(alpha = 0.12f))
            .clickable { onClick() }.pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 12.dp, vertical = 6.dp))
}

@Composable
private fun NoVlc(onBack: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Col.Bg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(520.dp)) {
            Text("Falta VLC", color = Col.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Noir+ usa VLC para reproducir vídeo. Instala VLC (versión de 64 bits) y vuelve a abrir Noir+.",
                color = Col.Sub, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp, bottom = 20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NButton("Descargar VLC", primary = true) {
                    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI("https://www.videolan.org/vlc/")) }
                }
                NButton("Volver") { onBack() }
            }
        }
    }
}


/** Arregla textos que llegan con la codificación cambiada (EspaÃ±ol → Español). */
internal fun fixMojibake(s: String): String {
    if (!s.contains('Ã') && !s.contains('Â')) return s
    for (cs in listOf("windows-1252", "ISO-8859-1")) {
        val r = runCatching { String(s.toByteArray(charset(cs)), Charsets.UTF_8) }.getOrNull() ?: continue
        if (!r.contains('\uFFFD')) return r
    }
    return s
}

private val regionNames = mapOf(
    "ES" to "España", "419" to "Latinoamérica", "MX" to "México", "AR" to "Argentina", "US" to "EE. UU.",
    "GB" to "Reino Unido", "BR" to "Brasil", "PT" to "Portugal", "FR" to "Francia", "CA" to "Canadá",
)

private val langNames = mapOf(
    "es" to "Español", "spa" to "Español", "spanish" to "Español", "castellano" to "Español", "español" to "Español",
    "en" to "Inglés", "eng" to "Inglés", "english" to "Inglés", "inglés" to "Inglés",
    "fr" to "Francés", "fre" to "Francés", "fra" to "Francés", "french" to "Francés",
    "de" to "Alemán", "ger" to "Alemán", "deu" to "Alemán", "german" to "Alemán",
    "it" to "Italiano", "ita" to "Italiano", "italian" to "Italiano",
    "pt" to "Portugués", "por" to "Portugués", "portuguese" to "Portugués",
    "ca" to "Catalán", "cat" to "Catalán", "catalan" to "Catalán",
    "ja" to "Japonés", "jpn" to "Japonés", "japanese" to "Japonés",
)

/**
 * Nombre limpio de una pista de VLC. Ej.: «Spanish - [EspaÃ±ol]» → «Español»,
 * «es-419--forced-- - [Español]» → «Español (Latinoamérica) · Forzados».
 */
internal fun trackLabel(raw: String, id: Int): String {
    val d = fixMojibake(raw).trim()
    if (d.isEmpty()) return "Pista $id"
    val m = Regex("""^(.*?)\s*-\s*\[(.+)]$""").find(d)
    var title = (m?.groupValues?.get(1) ?: d).trim()
    val bracket = m?.groupValues?.get(2)?.trim().orEmpty()

    val lower = title.lowercase()
    val forced = lower.contains("forced") || lower.contains("forzad")
    val sdh = Regex("""\b(sdh|cc)\b""").containsMatchIn(lower)
    // Código tipo es-ES, es-419, en-US al principio del título
    val code = Regex("""^([a-z]{2,3})[-_]([A-Za-z]{2}|\d{3})""").find(title)
    val region = code?.groupValues?.get(2)?.uppercase()?.let { regionNames[it] }
    val codeLang = code?.groupValues?.get(1)?.let { langNames[it.lowercase()] }

    val lang = langNames[bracket.lowercase()] ?: bracket.replaceFirstChar { it.uppercase() }.ifEmpty { null }
        ?: codeLang ?: langNames[lower]

    // Restos del título que aportan algo (p. ej. «Castellano AC3 5.1», «Comentarios»)
    title = title.replace(Regex("""^[a-z]{2,3}[-_]([A-Za-z]{2}|\d{3})""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""-*forced-*|forzados?|\b(sdh|cc)\b""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""^(track|pista)\s*\d+$""", RegexOption.IGNORE_CASE), "")
        .trim(' ', '-', '_', '·')
    if (title.isNotEmpty() && (langNames[title.lowercase()] != null || title.equals(lang, true))) title = ""

    val parts = mutableListOf<String>()
    parts += buildString {
        append(lang ?: title.ifEmpty { "Pista $id" })
        region?.let { append(" ($it)") }
    }
    if (lang != null && title.isNotEmpty()) parts += title
    if (forced) parts += "Forzados"
    if (sdh) parts += "Para sordos"
    return parts.joinToString(" · ")
}


/**
 * Pinta el fotograma de VLC. Se hace bajo el mismo cerrojo con el que VLC lo escribe, y si Skia no puede
 * pintarlo en ese instante (fotograma a medio cambiar de tamaño) se salta ese fotograma en vez de cerrar la app.
 */
@Composable
private fun VideoFrame(video: VlcVideo, img: ImageBitmap, format: Int, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        synchronized(video.lock) {
            if (video.released) return@Canvas
            val cur = video.frame.value ?: img
            val iw = cur.width.toFloat(); val ih = cur.height.toFloat()
            if (iw <= 0f || ih <= 0f) return@Canvas
            val sw = size.width; val sh = size.height
            val (dw, dh) = when (format) {
                2 -> sw to sh
                1 -> maxOf(sw / iw, sh / ih).let { k -> iw * k to ih * k }
                else -> minOf(sw / iw, sh / ih).let { k -> iw * k to ih * k }
            }
            runCatching {
                drawImage(
                    cur,
                    dstOffset = androidx.compose.ui.unit.IntOffset(((sw - dw) / 2).toInt(), ((sh - dh) / 2).toInt()),
                    dstSize = androidx.compose.ui.unit.IntSize(dw.toInt(), dh.toInt()),
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
                )
            }
        }
    }
}
