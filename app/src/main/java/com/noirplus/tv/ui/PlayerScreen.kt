package com.noirplus.tv.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C as MC
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.noirplus.tv.MainActivity
import com.noirplus.tv.data.Http
import com.noirplus.tv.data.PlayRequest
import com.noirplus.tv.data.Progress
import com.noirplus.tv.data.Repo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val ResizeModes = listOf(
    AspectRatioFrameLayout.RESIZE_MODE_FIT to "Ajustar",
    AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Rellenar",
    AspectRatioFrameLayout.RESIZE_MODE_FILL to "Estirar",
)

@SuppressLint("ClickableViewAccessibility")
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(req: PlayRequest) {
    // Para el panel: este aparato está reproduciendo (tipo y título)
    androidx.compose.runtime.DisposableEffect(req.key) {
        com.noirplus.tv.data.DeviceGate.reportPlaying(
            when { req.isLive -> "Directo"; req.parent != null || req.episodes.isNotEmpty() -> "Serie"; else -> "Película" },
            listOfNotNull(req.seriesName?.takeIf { it.isNotBlank() && !req.title.contains(it, true) }, req.title).joinToString(" · "))
        onDispose { com.noirplus.tv.data.DeviceGate.reportPlaying("", "") }
    }
    val ctx = LocalContext.current
    val src = Repo.source
    val prefs = Repo.prefs
    val dims = LocalDims.current
    // Móvil: lo que cabe en la ruedita. En la tele van siempre todas juntas, abajo y centradas (OptionStrip).
    val wheelKeys = QuickKeys
    val nav = LocalNav.current

    // Si esto mismo estaba puesto en pequeño, se sigue con ese reproductor, sin cortes; si había otra cosa, se suelta
    val adopted = remember { Mini.take(req) }
    val loadedIndex = remember { intArrayOf(req.channelIndex) } // canal que está cargado (mientras se pasa de uno a otro, no es el elegido)
    val fresh = remember { booleanArrayOf(adopted == null) } // false hasta que pasa la primera carga, que no hace falta
    // Lo que se está reproduciendo ahora (cambia con el siguiente episodio)
    var cur by remember { mutableStateOf(if (adopted != null && !req.isLive) adopted.req else req) }
    val channels = req.channels
    var index by remember { mutableIntStateOf(req.channelIndex.coerceIn(0, (channels.size - 1).coerceAtLeast(0))) }
    // Último canal visto, para el salto rápido con ▶ (el botón "canal anterior" de toda la vida)
    var prevIndex by remember { mutableIntStateOf(-1) }
    // Canal con el foco dentro de la lista lateral (para añadir/quitar de favoritos con ◀)
    var listFocus by remember { mutableIntStateOf(index) }
    val channel = channels.getOrNull(index)
    var url by remember { mutableStateOf(adopted?.req?.url ?: req.url) }
    var triedAlt by remember { mutableStateOf(false) }
    var retries by remember(url) { mutableIntStateOf(0) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Directo: calidades del mismo canal (mejor primero). Si una falla se prueba la siguiente.
    val curKey = if (cur.isLive) (channel?.key ?: cur.key) else ""
    val qualities = remember(curKey) { if (cur.isLive) com.noirplus.tv.data.LiveIndex.alternatives(curKey) else emptyList() }
    var qIdx by remember(curKey) { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    // Directo: se está reintentando un canal que se ha cortado (aviso discreto "Reconectando…")
    var reconnecting by remember { mutableStateOf(false) }
    // Sonido que este aparato no admite: aviso y, si hay otra pista que sí, se pasa a ella
    var audioNote by remember { mutableStateOf<String?>(null) }
    val audioState = remember { intArrayOf(0, if (adopted?.exo?.trackSelectionParameters?.disabledTrackTypes?.contains(MC.TRACK_TYPE_AUDIO) == true) 1 else 0, 0) } // [intentos de arreglo, 1 = audio quitado, 1 = ya avisado]
    var infoVisible by remember { mutableStateOf(true) }
    var controlsVisible by remember { mutableStateOf(false) }
    // Avance rápido con el mando: 10 s, y si se vuelve a pulsar seguido 20, 50 y 100 s
    val seek = remember { LongArray(3) } // [última pulsación, paso, 1 = modo avance]
    val firstBarBtn = remember { arrayOfNulls<View>(1) } // primer botón de opciones (Audio…) de la barra
    // Avance/retroceso continuo de la tele: 0 = parado, 1 = adelante, -1 = atrás; scanIdx = velocidad (SCAN_STEPS)
    var scanDir by remember { mutableIntStateOf(0) }
    var scanIdx by remember { mutableIntStateOf(0) }
    var seekLabel by remember { mutableStateOf<String?>(null) }
    var seekTick by remember { mutableIntStateOf(0) }
    var panelOpen by remember { mutableStateOf(false) }
    // Directo: lista de canales a la izquierda (se abre con ◀ sin dejar de ver el canal)
    var listOpen by remember { mutableStateOf(false) }
    // «De fondo»: menú y otros canales encima del vídeo (se abre con Atrás)
    var peek by remember { mutableStateOf(false) }
    val mem = LocalFocusMemory.current
    var panelSection by remember { mutableStateOf("all") }
    // Secciones desplegadas dentro de la ruedita (todas recogidas al abrir)
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    var speed by remember { mutableFloatStateOf(adopted?.exo?.playbackParameters?.speed ?: if (req.isLive) 1f else prefs.speedOf(req.parent ?: req.key)) }
    var tracksTick by remember { mutableIntStateOf(0) }
    // Tele: 0 = opciones, 1 = «Más», 2 = ajustar subtítulos (Atrás vuelve a la anterior)
    var panelLevel by remember { mutableIntStateOf(0) }
    var panelFrom by remember { mutableIntStateOf(0) } // desde dónde se abrió «Ajustar subtítulos»: la barra o «Más»
    // Botón en el que queda el mando al volver: el de la opción de la que vienes
    var panelBackTo by remember { mutableStateOf<String?>(null) }
    fun openPanel(sec: String) {
        panelLevel = if (sec == "subopts") 2 else 0
        panelBackTo = null
        expanded.clear()
        panelSection = sec
        panelOpen = true
    }
    var cues by remember { mutableStateOf<List<Cue>>(emptyList()) }
    var sessionDelay by remember { mutableIntStateOf(prefs.subDelayMs) }
    var resize by remember { mutableIntStateOf(0) }
    var nextCountdown by remember { mutableIntStateOf(-1) }
    var nextTotal by remember { mutableIntStateOf(8) }  // segundos iniciales de la cuenta atrás (para la barra)
    // Si descartas el aviso anticipado (30 s antes), no vuelve a salir hasta el final del capítulo
    var earlyNextCancelled by remember { mutableStateOf(false) }
    var formatToast by remember { mutableIntStateOf(0) }
    var showFormat by remember { mutableStateOf(false) }
    // Indicador de gestos: 0 nada, 1 brillo, 2 volumen
    var gesture by remember { mutableIntStateOf(0) }
    var gestureLevel by remember { mutableFloatStateOf(0f) }
    var gestureTick by remember { mutableIntStateOf(0) }
    val startApplied = remember { booleanArrayOf(adopted != null) }
    // «¿Seguir viendo?»: posición guardada mientras se pregunta (0 = no se pregunta)
    var askResume by remember { mutableStateOf(0L) }
    val backConsumed = remember { booleanArrayOf(false) }
    val viewRef = remember { arrayOfNulls<PlayerView>(1) }
    val panelFr = remember { FocusRequester() }
    val changes = prefs.changes.intValue
    // Directo: número que se está marcando con el mando y aviso si ese canal no existe
    var typed by remember { mutableStateOf("") }
    var noChannel by remember { mutableStateOf<String?>(null) }
    fun numberOf(i: Int): Int = req.channelNumbers.getOrNull(i) ?: (i + 1)
    // Avance a toques: posición a la que se va a saltar (-1 = ninguna) y segundos acumulados
    val tap = remember { longArrayOf(-1L, 0L) }
    // «Saltar intro»: [inicio del salto, fin, última vez, 1 = ignorar el próximo salto]
    val intro = remember { longArrayOf(0L, 0L, 0L, 0L) }
    var introTick by remember { mutableIntStateOf(0) }
    var showIntro by remember { mutableStateOf(false) }

    // El sonido lo descodifica la app (y se le pueden aclarar las voces) o va tal cual a la barra
    val ownSound = remember { prefs.speedOnTv || prefs.soundMode != 0 }
    val exo = remember { SoundMode.mode = if (dims.tv) prefs.soundMode else 0; adopted?.exo ?: buildPlayer(ctx, req.isLive) }
    val activity = remember { ctx.findActivity() }
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    SubtitleClock.delayUs = sessionDelay * 1000L

    // Móvil: horizontal mientras se reproduce; al salir, se restaura orientación y brillo.
    // Mientras se ve algo no se mide la velocidad de los canales (no se abre una segunda conexión)
    DisposableEffect(Unit) {
        com.noirplus.tv.data.LiveSpeed.paused = true
        onDispose { com.noirplus.tv.data.LiveSpeed.paused = false }
    }
    DisposableEffect(Unit) {
        val prev = activity?.requestedOrientation
        if (!dims.tv) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            if (!dims.tv && prev != null) activity?.requestedOrientation = prev
            activity?.window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = lp
            }
            if (dims.tv) FrameRate.reset(activity)
            SubtitleClock.delayUs = 0L
            com.noirplus.tv.data.Sync.request(800)
        }
    }

    fun brightness(): Float {
        val b = activity?.window?.attributes?.screenBrightness ?: -1f
        if (b >= 0f) return b
        return runCatching { Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
    }

    fun setBrightness(v: Float) {
        val w = activity?.window ?: return
        val lp = w.attributes
        lp.screenBrightness = v.coerceIn(0.02f, 1f)
        w.attributes = lp
    }

    fun volume(): Float {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
    }

    fun setVolume(v: Float) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v.coerceIn(0f, 1f) * max).roundToInt(), 0)
    }

    /** Aplica el gesto: modo 1 = brillo (izquierda), 2 = volumen (derecha). */
    fun applyGesture(mode: Int, level: Float) {
        val l = level.coerceIn(0f, 1f)
        if (mode == 1) setBrightness(l) else setVolume(l)
        gesture = mode
        gestureLevel = l
        gestureTick++
    }

    fun save() {
        saveProgressOf(cur, url, exo.currentPosition, exo.duration)
    }

    /** Lo que se está viendo, tal cual, para seguir con ello fuera del reproductor (o null si no toca). */
    fun toMini(): PlayRequest? {
        if (!dims.tv || cur.isTest || prefs.miniMode == Mini.OFF || error != null || askResume > 0 || !exo.playWhenReady) return null
        if (exo.playbackState != Player.STATE_READY && exo.playbackState != Player.STATE_BUFFERING) return null
        val c = cur
        if (!c.isLive) {
            val d = exo.duration
            // En los créditos no tiene sentido seguir
            return if (d > 0 && exo.currentPosition > d * 0.95) null else c.copy(url = url, startMs = 0L, askResume = false)
        }
        val i = loadedIndex[0]
        val ch = channels.getOrNull(i) ?: return c.copy(url = url)
        return c.copy(url = url, title = ch.name, key = ch.key, image = ch.image, channelIndex = i)
    }
    fun leave() { mem.restore = true; nav.pop() }

    fun nextRequest(): PlayRequest? {
        val c = cur
        val ni = c.episodeIndex + 1
        if (c.episodeIndex < 0 || ni >= c.episodes.size || src == null) return null
        val ep = c.episodes[ni]
        return c.copy(
            url = src.episodeUrl(ep),
            title = "${c.seriesName ?: ""} · T${ep.season} E${ep.number}",
            key = "EP:${ep.id}",
            image = ep.image ?: c.image,
            startMs = 0L,
            episodeIndex = ni,
        )
    }

    fun playNext() {
        val n = nextRequest() ?: return
        save()
        nextCountdown = -1
        startApplied[0] = false
        cur = n
        url = n.url
    }

    fun prevRequest(): PlayRequest? {
        val c = cur
        val pi = c.episodeIndex - 1
        if (c.episodeIndex < 0 || pi < 0 || pi >= c.episodes.size || src == null) return null
        val ep = c.episodes[pi]
        return c.copy(
            url = src.episodeUrl(ep),
            title = "${c.seriesName ?: ""} · T${ep.season} E${ep.number}",
            key = "EP:${ep.id}",
            image = ep.image ?: c.image,
            startMs = 0L,
            episodeIndex = pi,
        )
    }

    fun playPrev() {
        val p = prevRequest() ?: return
        save()
        nextCountdown = -1
        startApplied[0] = false
        cur = p
        url = p.url
    }

    fun playEpisode(i: Int) {
        val n = episodeRequest(cur, i) ?: return
        save()
        nextCountdown = -1
        startApplied[0] = false
        val at = prefs.progress(n.key)?.position ?: 0L
        cur = n.copy(startMs = at, askResume = false)
        url = n.url
    }

    // Reproductor para la VISTA (botones nativos anterior/siguiente de ExoPlayer): como la app gestiona los
    // episodios por su cuenta (no como lista de reproducción), hay que decirle al control que esos botones
    // existen y redirigirlos a los episodios. «Siguiente» = próximo capítulo; «Anterior» = reinicia y, si ya
    // está al principio, capítulo anterior (como un reproductor de música).
    val uiPlayer = remember(exo) {
        object : androidx.media3.common.ForwardingPlayer(exo) {
            override fun isCommandAvailable(command: Int): Boolean = when (command) {
                androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT,
                androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> nextRequest() != null
                androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS,
                androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> !cur.isLive
                else -> super.isCommandAvailable(command)
            }
            override fun getAvailableCommands(): androidx.media3.common.Player.Commands {
                val b = androidx.media3.common.Player.Commands.Builder().addAll(super.getAvailableCommands())
                if (nextRequest() != null) {
                    b.add(androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT)
                    b.add(androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                }
                if (!cur.isLive) {
                    b.add(androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS)
                    b.add(androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                }
                return b.build()
            }
            override fun seekToNext() { playNext() }
            override fun seekToNextMediaItem() { playNext() }
            override fun hasNextMediaItem(): Boolean = nextRequest() != null
            override fun seekToPrevious() { if (currentPosition > 3000L) seekTo(0L) else playPrev() }
            override fun seekToPreviousMediaItem() { playPrev() }
            override fun hasPreviousMediaItem(): Boolean = prevRequest() != null
        }
    }

    fun cancelNext() {
        nextCountdown = -1
        earlyNextCancelled = true
        viewRef[0]?.requestFocus()
    }

    /** Un toque de flecha: 10 s. Si se pulsa seguido se van sumando y se salta una sola vez. */
    fun tapSeek(dir: Int) {
        val dur = exo.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val base = if (tap[0] >= 0) tap[0] else exo.currentPosition
        tap[0] = (base + dir * 10_000L).coerceIn(0L, (dur - 1000).coerceAtLeast(0))
        tap[1] += dir * 10L
        seekLabel = (if (tap[1] < 0) "« " else "» ") + "${abs(tap[1])} s  ·  ${clock(tap[0])}"
        seekTick++
    }

    fun skipIntro() {
        val (a, b) = cur.parent?.let { prefs.introOf(it) } ?: return
        val p = exo.currentPosition
        intro[3] = 1L
        exo.seekTo(if (p in a..b) b else p + (b - a))
        showIntro = false
    }

    /** «En esta serie no»: la intro cambia de sitio y el botón molesta. */
    fun noIntro() {
        prefs.setIntroOff(cur.parent ?: return, true)
        showIntro = false
        audioNote = "«Saltar intro» ya no saldrá en esta serie." + if (dims.tv) " Para recuperarlo: opciones › Más › Saltar intro." else ""
    }

    fun handleKey(ev: KeyEvent): Boolean {
        val down = ev.action == KeyEvent.ACTION_DOWN
        // Parado por el apagado automático: OK sigue, Atrás sale
        if (Sleep.fired.value) {
            when (ev.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> return false
                KeyEvent.KEYCODE_BACK -> if (!down) { Sleep.clear(); leave() }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ->
                    if (!down) {
                        Sleep.clear()
                        viewRef[0]?.keepScreenOn = true
                        when {
                            cur.isLive -> { exo.prepare(); exo.playWhenReady = true }
                            exo.playbackState == Player.STATE_ENDED -> if (nextRequest() != null) playNext() else leave()
                            else -> exo.playWhenReady = true
                        }
                    }
            }
            return true
        }
        // Preguntando «¿Seguir viendo?»: el mando va a los botones
        if (askResume > 0) return false
        // Menú encima del vídeo: el mando va por él; Atrás sale y el vídeo se queda de fondo
        if (peek) {
            if (ev.keyCode == KeyEvent.KEYCODE_BACK) { if (!down) leave(); return true }
            return false
        }
        // Con el panel de opciones abierto, el mando lo controla Compose (Atrás lo cierra).
        if (panelOpen) {
            if (ev.keyCode == KeyEvent.KEYCODE_BACK) {
                if (!down) {
                    if (dims.tv && panelLevel > 0 && panelSection != "subopts") { if (panelLevel == 2) { panelBackTo = "subs"; panelLevel = panelFrom } else { panelBackTo = "more"; panelLevel = 0 } } else panelOpen = false
                }
                return true
            }
            return false
        }
        // Con la lista de canales abierta, el mando la recorre; Atrás o ▶ la cierran; ◀ marca favorito
        if (listOpen) {
            if (ev.keyCode == KeyEvent.KEYCODE_BACK || ev.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (!down) listOpen = false
                return true
            }
            if (ev.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down && ev.repeatCount == 0) channels.getOrNull(listFocus)?.let { prefs.toggleFavorite(it) }
                return true
            }
            return false
        }
        // «Saltar intro» en pantalla: Atrás lo quita en esta serie (y el vídeo sigue)
        if (showIntro && !controlsVisible && ev.keyCode == KeyEvent.KEYCODE_BACK) { if (!down) noIntro(); return true }
        if (ev.keyCode == KeyEvent.KEYCODE_MENU || ev.keyCode == KeyEvent.KEYCODE_CAPTIONS || ev.keyCode == KeyEvent.KEYCODE_SETTINGS ||
            ev.keyCode == KeyEvent.KEYCODE_INFO
        ) {
            if (down) openPanel("all")
            return true
        }
        // «A continuación»: el mando elige entre Ver ahora y Cancelar; Atrás también cancela
        if (nextCountdown >= 0 && nextRequest() != null) {
            when (ev.keyCode) {
                KeyEvent.KEYCODE_BACK -> { if (!down) cancelNext(); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> return false
            }
        }
        if (cur.isLive) {
            // Marcar el número del canal
            val digit = when (ev.keyCode) {
                in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> ev.keyCode - KeyEvent.KEYCODE_0
                in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> ev.keyCode - KeyEvent.KEYCODE_NUMPAD_0
                else -> -1
            }
            if (digit >= 0 && channels.size > 1) {
                if (down && ev.repeatCount == 0 && typed.length < 4) { noChannel = null; typed += digit }
                return true
            }
            when (ev.keyCode) {
                KeyEvent.KEYCODE_BACK -> if (dims.tv && prefs.miniMode == Mini.BACK && toMini() != null) {
                    if (!down) { infoVisible = false; peek = true }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                    if (down && channels.size > 1) index = (index - 1 + channels.size) % channels.size
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    if (down && channels.size > 1) index = (index + 1) % channels.size
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (down && ev.repeatCount == 0) infoVisible = !infoVisible
                    return true
                }
                // ◀ abre la lista de canales sin parar el que estás viendo
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (down && ev.repeatCount == 0 && channels.size > 1) { listOpen = true; infoVisible = false }
                    return true
                }
                // ▶ salta al último canal visto (como el botón "canal anterior" de la tele)
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (down && ev.repeatCount == 0 && prevIndex in channels.indices && prevIndex != index) {
                        index = prevIndex; infoVisible = true
                    }
                    return true
                }
            }
            return false
        }
        val view = viewRef[0] ?: return false
        if (ev.keyCode == KeyEvent.KEYCODE_BACK) {
            if (down && scanDir != 0) {
                scanDir = 0
                backConsumed[0] = true
                return true
            }
            if (down && view.isControllerFullyVisible) {
                view.hideController()
                backConsumed[0] = true
                return true
            }
            if (!down && backConsumed[0]) {
                backConsumed[0] = false
                return true
            }
            if (dims.tv && prefs.miniMode == Mini.BACK && toMini() != null) {
                if (!down) peek = true
                return true
            }
            return false
        }
        fun seekBtn(fwd: Boolean): View? = view.findViewById<View>(
            if (fwd) androidx.media3.ui.R.id.exo_ffwd_with_amount else androidx.media3.ui.R.id.exo_rew_with_amount
        ) ?: view.findViewById(if (fwd) androidx.media3.ui.R.id.exo_ffwd else androidx.media3.ui.R.id.exo_rew)
        if (dims.tv) {
            // Izquierda/derecha: un toque salta 10 s (se suman si pulsas seguido). Mantener pulsado avanza sin parar,
            // cada vez más rápido, y se para al soltar. seek[2] = 1 mientras se está moviendo con las flechas.
            val arrow = ev.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || ev.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
            if (arrow && (!view.isControllerFullyVisible || seek[2] == 1L)) {
                val dir = if (ev.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                when {
                    down && ev.repeatCount == 0 -> {
                        scanDir = 0
                        seek[1] = 0L
                        view.showController()
                        seek[2] = 1L
                        view.post { view.findViewById<View>(androidx.media3.ui.R.id.exo_play_pause)?.requestFocus() }
                        tapSeek(dir)
                    }
                    down && ev.repeatCount >= 3 && seek[1] == 0L -> {
                        seek[1] = 1L
                        seek[2] = 1L
                        scanIdx = 0
                        scanDir = dir
                    }
                    !down && seek[1] == 1L -> { seek[1] = 0L; scanDir = 0 }
                }
                return true
            }
            if (seek[2] == 1L && down) {
                // OK pausa o sigue; arriba y abajo pasan a los botones de los controles
                if (ev.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || ev.keyCode == KeyEvent.KEYCODE_ENTER) {
                    if (ev.repeatCount == 0) { if (exo.isPlaying) exo.pause() else exo.play() }
                    return true
                }
                if (ev.keyCode == KeyEvent.KEYCODE_DPAD_UP || ev.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) seek[2] = 0L
            }
            if (seek[2] == 1L && (ev.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || ev.keyCode == KeyEvent.KEYCODE_ENTER)) return true
            if (view.isControllerFullyVisible && (ev.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || ev.keyCode == KeyEvent.KEYCODE_ENTER)) {
                val f = view.findFocus()
                val fwd = when {
                    f != null && f === seekBtn(true) -> true
                    f != null && f === seekBtn(false) -> false
                    else -> null
                }
                if (fwd != null) {
                    if (down && ev.repeatCount == 0) {
                        val dir = if (fwd) 1 else -1
                        if (scanDir == dir) scanIdx = (scanIdx + 1).coerceAtMost(SCAN_STEPS.size - 1)
                        else { scanDir = dir; scanIdx = 0 }
                        view.showController()
                    }
                    return true
                }
            }
            // Flecha abajo con los controles ocultos: abre los controles con el foco en Audio / Subtítulos / opciones
            if (!view.isControllerFullyVisible && ev.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down && ev.repeatCount == 0) {
                    seek[2] = 0L
                    view.showController()
                    view.post {
                        (firstBarBtn[0] ?: view.findViewById<View>(androidx.media3.ui.R.id.exo_play_pause))?.requestFocus()
                    }
                }
                return true
            }
        }
        if (!view.isControllerFullyVisible) {
            when (ev.keyCode) {
                // OK del centro: pausa / reanuda sin abrir los controles
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (down && ev.repeatCount == 0) {
                        if (showIntro) skipIntro() else if (exo.isPlaying) exo.pause() else exo.play()
                    }
                    return true
                }
                // Flecha arriba: audio y subtítulos juntos
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (down && ev.repeatCount == 0) openPanel("av")
                    return true
                }
                // Flecha abajo (móvil con mando): elegir subtítulos
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (down && ev.repeatCount == 0) openPanel("av")
                    return true
                }
            }
        }
        if (down && !view.isControllerFullyVisible) {
            when (ev.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    exo.seekTo((exo.currentPosition - 10_000).coerceAtLeast(0))
                    view.showController()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    exo.seekTo(exo.currentPosition + 10_000)
                    view.showController()
                    return true
                }
            }
        }
        return false
    }

    // Cambio de canal (zapping)
    val lastIdxHolder = loadedIndex
    LaunchedEffect(index) {
        if (index != lastIdxHolder[0]) {
            // Pasando canales rápido solo se abre el último: los de en medio no gastan conexión del proveedor
            infoVisible = true
            delay(400)
            prevIndex = lastIdxHolder[0]
            lastIdxHolder[0] = index
        }
        if (cur.isLive && channel != null && src != null && fresh[0]) {
            val u = src.streamUrl(channel)
            if (u.isNotEmpty() && u != url) {
                triedAlt = false
                url = u
            }
            infoVisible = true
        }
    }

    // Número marcado: al dejar de pulsar un momento, se va a ese canal
    LaunchedEffect(typed) {
        if (typed.isEmpty()) return@LaunchedEffect
        delay(if (typed.length >= 4) 500 else 1500)
        val n = typed.toIntOrNull() ?: 0
        val i = channels.indices.firstOrNull { numberOf(it) == n }
        if (i != null) { index = i; infoVisible = true } else noChannel = "No hay canal $n"
        typed = ""
    }
    LaunchedEffect(noChannel) { if (noChannel != null) { delay(1800); noChannel = null } }

    // Se aprende la intro de cada serie: si en dos capítulos saltas al principio el mismo trozo (de 25 a 150 s), después se ofrece
    LaunchedEffect(introTick) {
        if (introTick == 0) return@LaunchedEffect
        delay(8000)
        val a = intro[0]; val b = intro[1]
        intro[2] = 0L
        val par = cur.parent
        if (par != null && a in 3_000L..300_000L && b - a in 25_000L..150_000L) prefs.learnIntro(par, cur.key, a, b)
    }
    LaunchedEffect(cur.key) {
        showIntro = false
        val par = cur.parent
        if (cur.isLive || par == null) return@LaunchedEffect
        var left = 12_000 // se ofrece 12 segundos y se quita solo, para que OK vuelva a ser la pausa
        while (true) {
            delay(700)
            val r = if (!prefs.introButton || prefs.introOff(par)) null else prefs.introOf(par)
            val p = exo.currentPosition
            val inside = r != null && nextCountdown < 0 && p >= r.first - 5_000 && p < r.second - 8_000
            if (!inside) left = 12_000 else if (showIntro && exo.isPlaying && !controlsVisible) left -= 700
            showIntro = inside && left > 0
        }
    }

    // Al salir con Home, apagar la tele o bloquear el móvil: se guarda y se para. El directo suelta la conexión.
    val life = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(life) {
        var stopped = false
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                stopped = true
                scanDir = 0
                save()
                if (cur.isLive) exo.stop() else exo.pause()
            } else if (e == androidx.lifecycle.Lifecycle.Event.ON_START && stopped) {
                stopped = false
                if (Sleep.fired.value) return@LifecycleEventObserver
                if (cur.isLive) { exo.prepare(); exo.playWhenReady = true } else viewRef[0]?.showController()
            }
        }
        life.lifecycle.addObserver(obs)
        onDispose { life.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(url) {
        // Viene de estar en pequeño: ya está en marcha, no se vuelve a cargar
        if (!fresh[0]) {
            fresh[0] = true
            cues = exo.currentCues.cues
            tracksTick++
            if (adopted != null && adopted.req !== req && !req.isLive && req.startMs == 0L) exo.seekTo(0L)
            exo.playWhenReady = true
            return@LaunchedEffect
        }
        tap[0] = -1L; tap[1] = 0L
        intro[2] = 0L
        error = null
        reconnecting = false
        audioNote = null
        audioState[0] = 0; audioState[2] = 0
        if (audioState[1] == 1) {
            audioState[1] = 0
            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_AUDIO, false).build()
        }
        cues = emptyList()
        // Idioma de audio y subtítulos que elegiste la última vez en esta serie
        if (!cur.isLive) cur.parent?.let { prefs.seriesTracks(it) }?.let { (a, t) ->
            val b = exo.trackSelectionParameters.buildUpon().clearOverrides()
            if (a != null) b.setPreferredAudioLanguages(a, "es", "spa")
            if (t == "off") b.setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, true)
            else if (t != null) b.setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, false).setPreferredTextLanguages(t)
            exo.trackSelectionParameters = b.build()
        }
        exo.setMediaItem(MediaItem.fromUri(url))
        exo.repeatMode = if (cur.isTest) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        com.noirplus.tv.data.DeviceGate.Qos.begin()
        exo.prepare()
        var ask = false
        if (!startApplied[0]) {
            startApplied[0] = true
            if (!cur.isLive && cur.startMs > 0) {
                if (cur.askResume) { askResume = cur.startMs; ask = true } else exo.seekTo(cur.startMs)
            }
        }
        exo.playWhenReady = !ask
    }

    LaunchedEffect(infoVisible, index) {
        if (infoVisible) {
            delay(4000)
            infoVisible = false
        }
    }

    var fps by remember(cur.key) { mutableFloatStateOf(0f) } // fotogramas por segundo del vídeo (0 = aún no se sabe)
    LaunchedEffect(speed) {
        exo.setPlaybackSpeed(speed)
        // La próxima vez, esta serie (o esta película) se abre a la misma velocidad
        if (!cur.isLive) prefs.setSpeedOf(cur.parent ?: cur.key, speed)
        // Se comprueba que de verdad va a esa velocidad (queda en el registro del sistema)
        if (speed != 1f) {
            delay(3000)
            val p0 = exo.currentPosition; val t0 = System.currentTimeMillis()
            delay(4000)
            if (exo.isPlaying) {
                android.util.Log.d("NoirVel", "pedida $speed real ${(exo.currentPosition - p0) / (System.currentTimeMillis() - t0).toFloat()}")
                if (dims.tv) android.util.Log.d("NoirImagen", "a $speed de $fps, ms por fotograma: ${FrameRate.gaps(exo, 5000)}")
            }
        }
    }

    // Tele: la pantalla, a los fotogramas de la película o del capítulo (en directo no se toca, para no cortar al cambiar de canal)
    // Al cambiar la velocidad se vuelve a mirar: a 1,20× ya no son los mismos fotogramas por segundo
    LaunchedEffect(cur.key, speed) {
        if (!dims.tv || cur.isLive || !prefs.matchFps) return@LaunchedEffect
        if (fps == 0f) fps = FrameRate.detect(exo) ?: return@LaunchedEffect
        else delay(900) // por si se pulsa varias veces seguidas
        FrameRate.match(activity, exo, fps, speed)
    }

    // Tele: qué trae el vídeo (4K, HDR, Dolby…). Sale unos segundos al empezar y, después, con los controles
    var seenHdr by remember(url) { mutableStateOf<String?>(null) }
    var showInfo by remember { mutableStateOf(false) }
    val info = remember(tracksTick, seenHdr, url) { if (dims.tv) VideoInfo.of(exo.currentTracks, seenHdr)?.takeIf { !cur.isLive || it.hdr != null } else null }
    LaunchedEffect(url, info?.hdr, info == null, askResume > 0) {
        val i = info ?: return@LaunchedEffect
        if (askResume > 0) return@LaunchedEffect
        while (!exo.isPlaying) delay(200)
        android.util.Log.d("NoirHdr", "${i.hdr ?: "normal"} ${i.rest} pantalla ${VideoInfo.screen(activity)} formato ${exo.videoFormat?.codecs} ${exo.videoFormat?.colorInfo}")
        if (audioNote == null) VideoInfo.warning(i, VideoInfo.screen(activity))?.let { audioNote = it }
        showInfo = true
        try { delay(7000) } finally { showInfo = false }
    }
    LaunchedEffect(url) {
        if (!dims.tv || cur.isLive) return@LaunchedEffect
        while (exo.videoFormat == null || !exo.isPlaying) delay(300)
        val f = exo.videoFormat ?: return@LaunchedEffect
        // Solo si el archivo no dice nada y podría ser HDR
        if (f.sampleMimeType !in listOf("video/hevc", "video/av01", "video/x-vnd.on2.vp9") || (f.colorInfo?.colorTransfer ?: -1) != -1) return@LaunchedEffect
        seenHdr = VideoInfo.look(exo)
    }

    LaunchedEffect(audioNote) { if (audioNote != null) { delay(9000); audioNote = null } }

    // Apagado automático: baja el volumen poco a poco, guarda y para. La pantalla se queda en negro.
    LaunchedEffect(Sleep.fired.value) {
        if (!Sleep.fired.value) return@LaunchedEffect
        panelOpen = false; listOpen = false; infoVisible = false; nextCountdown = -1
        viewRef[0]?.hideController()
        try {
            if (exo.isPlaying) for (i in 19 downTo 0) { exo.volume = i / 20f; delay(150) }
            save()
            if (cur.isLive) exo.stop() else exo.pause()
            viewRef[0]?.keepScreenOn = false // así la tele se puede dormir sola
        } finally { exo.volume = 1f }
    }

    // Bucle del avance continuo: cada segundo salta los segundos de la velocidad elegida, hasta pausar
    LaunchedEffect(scanDir, scanIdx) {
        // Al parar el avance (pausa, atrás o final) se quita el aviso de velocidad
        if (scanDir == 0) { seekLabel = null; return@LaunchedEffect }
        var turns = 0
        while (scanDir != 0) {
            // Manteniendo la flecha, cada 3 segundos va más rápido
            if (seek[1] == 1L && turns >= 3 && scanIdx < SCAN_STEPS.size - 1) { scanIdx++; break }
            turns++
            val stepS = SCAN_STEPS[scanIdx.coerceIn(0, SCAN_STEPS.size - 1)]
            seekLabel = (if (scanDir > 0) "» " else "« ") + "$stepS s"
            val dur = exo.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
            val to = exo.currentPosition + scanDir * stepS * 1000L
            if (to <= 0 || to >= dur - 1000) {
                exo.seekTo(to.coerceIn(0, (dur - 1000).coerceAtLeast(0)))
                scanDir = 0
                break
            }
            exo.seekTo(to)
            viewRef[0]?.showController()
            delay(1000)
        }
        if (scanDir == 0) seekLabel = null
    }

    LaunchedEffect(seekTick) {
        if (seekTick == 0) return@LaunchedEffect
        delay(350)
        if (tap[0] >= 0) { exo.seekTo(tap[0]); viewRef[0]?.showController() }
        tap[0] = -1L
        delay(1000)
        tap[1] = 0L
        if (scanDir == 0) seekLabel = null
    }

    LaunchedEffect(formatToast) {
        if (formatToast > 0) {
            showFormat = true
            delay(1300)
            showFormat = false
        }
    }

    LaunchedEffect(gestureTick) {
        if (gesture != 0) {
            delay(900)
            gesture = 0
        }
    }

    // Con «A continuación» a la vista, los controles se quitan: al acabar el capítulo salían solos y le robaban el mando
    LaunchedEffect(nextCountdown >= 0) {
        val v = viewRef[0] ?: return@LaunchedEffect
        v.controllerAutoShow = nextCountdown < 0
        if (nextCountdown >= 0) { v.hideController(); delay(80); v.hideController() }
    }

    // Cuenta atrás del siguiente episodio
    LaunchedEffect(nextCountdown) {
        if (nextCountdown > 0) {
            delay(1000)
            nextCountdown -= 1
        } else if (nextCountdown == 0) {
            playNext()
        }
    }

    // Si el episodio llega desde "Continuar viendo" (sin la cola de episodios), se cargan los de la serie.
    // Así vuelven a funcionar el salto automático, el botón "Ir a capítulos" y el avance al terminar.
    LaunchedEffect(cur.key) {
        val c = cur
        val parent = c.parent
        if (!c.isLive && c.episodes.isEmpty() && parent != null && parent.startsWith("SERIES:") && src != null) {
            val sItem = com.noirplus.tv.data.Item(parent.removePrefix("SERIES:"), c.seriesName ?: c.title.substringBefore(" · "), c.image, com.noirplus.tv.data.Kind.SERIES)
            val sd = runCatching { src.seriesDetails(sItem) }.getOrNull() ?: return@LaunchedEffect
            val all = sd.seasons.toSortedMap().values.flatten()
            val idx = all.indexOfFirst { "EP:${it.id}" == c.key }
            if (idx >= 0 && cur.key == c.key) cur = cur.copy(episodes = all, episodeIndex = idx, seriesName = sItem.name)
        }
    }

    // Lo que se ve de verdad, segundo a segundo (lo que se adelanta no cuenta): para «Continuar viendo» y las recomendaciones
    LaunchedEffect(Unit) { while (true) { delay(1000); if (!cur.isLive && !cur.isTest && exo.isPlaying) com.noirplus.tv.data.Seen.tick(cur, exo.currentPosition, exo.duration) } }

    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            save()
        }
    }

    // Saltar al siguiente capítulo ~30 s antes del final, para no quedarse en los créditos.
    LaunchedEffect(cur.key) {
        earlyNextCancelled = false  // nuevo capítulo: el aviso anticipado vuelve a estar disponible
        while (true) {
            delay(1000)
            if (cur.isLive || !prefs.autoNext || nextCountdown >= 0 || earlyNextCancelled || Sleep.atEnd.value || Sleep.fired.value) continue
            val d = exo.duration; val p = exo.currentPosition
            if (d > 0 && p >= d - 30_000) {
                val n = nextRequest() ?: continue
                prefs.markWatched(cur.parent ?: cur.key)
                prefs.saveProgress(Progress(n.key, n.title, n.image, n.url, 0L, 0L, System.currentTimeMillis(), n.parent))
                nextTotal = 8; nextCountdown = 8
            }
        }
    }

    val thisDevice = if (dims.tv) "Esta tele" else "Este aparato"
    fun langName(code: String?): String? = code?.takeIf { it.isNotBlank() && it != "und" }
        ?.let { java.util.Locale.forLanguageTag(it).getDisplayLanguage(java.util.Locale("es", "ES")) }?.takeIf { it.isNotBlank() }

    /** Avisa (una vez por vídeo) si el audio, o el del idioma preferido, no se puede oír en este aparato. */
    fun checkAudio(tracks: androidx.media3.common.Tracks) {
        if (audioState[2] == 1 || audioState[1] == 1) return
        val groups = tracks.groups.filter { it.type == MC.TRACK_TYPE_AUDIO && it.length > 0 }
        val bad = groups.filter { g -> (0 until g.length).none { g.isTrackSupported(it, true) } }
        if (bad.isEmpty()) return
        val msg = if (bad.size == groups.size) {
            "$thisDevice no admite el sonido de este vídeo (${audioCodecName(bad[0].getTrackFormat(0).sampleMimeType)}): se ve sin audio."
        } else {
            val want = exo.trackSelectionParameters.preferredAudioLanguages.firstOrNull() ?: "es"
            val lost = bad.firstOrNull { it.getTrackFormat(0).language == want }?.getTrackFormat(0) ?: return
            val now = groups.firstOrNull { it.isSelected }?.getTrackFormat(0) ?: return
            if (now.language == want) return
            "$thisDevice no admite el audio en ${langName(want) ?: want} (${audioCodecName(lost.sampleMimeType)}): suena " +
                (langName(now.language)?.let { "en $it." } ?: "otra pista.")
        }
        audioState[2] = 1
        audioNote = msg
        com.noirplus.tv.data.ErrorLog.note("Audio no compatible", null, bad.joinToString { audioCodecName(it.getTrackFormat(0).sampleMimeType) })
    }

    /** El fallo es del audio: primero se reintenta, después se pasa a otra pista y, si no hay, se sigue sin sonido. */
    fun fixAudio(e: PlaybackException): Boolean {
        val x = e as? androidx.media3.exoplayer.ExoPlaybackException
        val isAudio = e.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
            e.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ||
            (x != null && x.type == androidx.media3.exoplayer.ExoPlaybackException.TYPE_RENDERER &&
                x.rendererIndex in 0 until exo.rendererCount && exo.getRendererType(x.rendererIndex) == MC.TRACK_TYPE_AUDIO)
        if (!isAudio || audioState[1] == 1) return false
        audioState[0]++
        if (audioState[0] > 1) {
            val groups = exo.currentTracks.groups.filter { it.type == MC.TRACK_TYPE_AUDIO }
            val now = groups.firstOrNull { it.isSelected }
            val codec = audioCodecName(now?.getTrackFormat(0)?.sampleMimeType)
            val other = if (audioState[0] == 2) groups.firstOrNull { g -> g !== now && g.isTrackSupported(0) } else null
            val b = exo.trackSelectionParameters.buildUpon()
            if (other != null) {
                b.setOverrideForType(androidx.media3.common.TrackSelectionOverride(other.mediaTrackGroup, 0))
                audioNote = "$thisDevice no ha podido con el audio ($codec): se ha puesto otra pista" +
                    (langName(other.getTrackFormat(0).language)?.let { " ($it)." } ?: ".")
            } else {
                b.setTrackTypeDisabled(MC.TRACK_TYPE_AUDIO, true)
                audioState[1] = 1
                audioNote = "$thisDevice no ha podido con el sonido de este vídeo ($codec): se ve sin audio."
            }
            audioState[2] = 1
            exo.trackSelectionParameters = b.build()
        }
        exo.prepare()
        return true
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                com.noirplus.tv.data.ErrorLog.note("Reproducción", e, "Código: ${e.errorCodeName}")
                com.noirplus.tv.data.DeviceGate.Qos.error(e.errorCodeName)
                // Cortes de red pasajeros (wifi, timeout, fallo puntual): se reintenta sin tocar el stream.
                val transient = e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                    e.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                    e.errorCode == PlaybackException.ERROR_CODE_TIMEOUT ||
                    e.errorCode == PlaybackException.ERROR_CODE_UNSPECIFIED
                when {
                    fixAudio(e) -> {}
                    e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                        exo.seekToDefaultPosition()
                        exo.prepare()
                    }
                    // Corte pasajero: hasta 3 reintentos silenciosos, con una espera que va creciendo.
                    cur.isLive && transient && retries < 3 -> {
                        retries += 1
                        reconnecting = true
                        scope.launch { kotlinx.coroutines.delay(1200L * retries); exo.prepare(); exo.playWhenReady = true }
                    }
                    // Si el canal falla en HLS probamos en TS (y al revés).
                    cur.isLive && !triedAlt && (url.endsWith(".m3u8") || url.endsWith(".ts")) -> {
                        triedAlt = true
                        reconnecting = true
                        url = if (url.endsWith(".m3u8")) url.removeSuffix(".m3u8") + ".ts" else url.removeSuffix(".ts") + ".m3u8"
                    }
                    // Después, la siguiente calidad del mismo canal
                    cur.isLive && src != null && qIdx + 1 < qualities.size -> {
                        qIdx += 1
                        triedAlt = false
                        reconnecting = true
                        url = src.streamUrl(qualities[qIdx])
                    }
                    // El servidor ha dicho que no (lleno, cuenta, conexiones): dos reintentos a los 3 s.
                    httpCode(e) != null && retries < 2 -> {
                        retries += 1
                        reconnecting = true
                        scope.launch { kotlinx.coroutines.delay(3000); exo.prepare(); exo.playWhenReady = true }
                    }
                    else -> {
                        reconnecting = false
                        // El aparato no puede con la imagen: se dice qué trae
                        val v = if (dims.tv && e.errorCode in 4000..4999) VideoInfo.of(exo.currentTracks, null) else null
                        error = if (v == null) playError(e) else "Esta tele no puede con este vídeo (${listOfNotNull(v.rest.firstOrNull(), v.hdr).joinToString(" · ")}).\n(${e.errorCodeName})"
                    }
                }
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason != Player.DISCONTINUITY_REASON_SEEK || cur.isLive || cur.parent == null) return
                if (intro[3] == 1L) { intro[3] = 0L; return }
                val now = System.currentTimeMillis()
                if (now - intro[2] > 8000) intro[0] = oldPosition.positionMs
                intro[1] = newPosition.positionMs
                intro[2] = now
                introTick++
            }

            // La pausa para el avance continuo
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady) scanDir = 0
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                tracksTick++
                checkAudio(tracks)
            }

            override fun onCues(cueGroup: CueGroup) {
                cues = cueGroup.cues
            }

            override fun onPlaybackStateChanged(state: Int) {
                // Calidad para el panel: cuánto tarda en arrancar y cuántas veces se para a cargar
                if (state == Player.STATE_READY) { com.noirplus.tv.data.DeviceGate.Qos.ready(); reconnecting = false }
                if (state == Player.STATE_BUFFERING && exo.playWhenReady) com.noirplus.tv.data.DeviceGate.Qos.stall()
                if (state == Player.STATE_ENDED && !cur.isLive) {
                    // Registrar lo terminado (la serie por su clave, o la peli) como señal para "Recomendados para ti"
                    prefs.markWatched(cur.parent ?: cur.key)
                    val n = nextRequest()
                    if (n != null) {
                        // La serie se queda en "Continuar viendo" apuntando al siguiente capítulo
                        // (aunque el salto automático esté apagado o se salga durante la cuenta atrás).
                        prefs.saveProgress(Progress(n.key, n.title, n.image, n.url, 0L, 0L, System.currentTimeMillis(), n.parent))
                        if (prefs.autoNext && nextCountdown < 0 && !Sleep.atEnd.value && !Sleep.fired.value) { nextTotal = 8; nextCountdown = 8 }
                    } else prefs.removeProgress(cur.key)
                    if (Sleep.atEnd.value) Sleep.fire()
                }
            }
        }
        exo.addListener(listener)
        MainActivity.keyHandler = { ev -> handleKey(ev) }
        onDispose {
            save()
            MainActivity.keyHandler = null
            exo.removeListener(listener)
            viewRef[0]?.player = null
            // En la tele, al salir, el vídeo puede seguir en pequeño
            val go = if (nav.top !is Screen.Player && nav.top != Screen.Setup && life.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) toMini() else null
            if (go != null) Mini.start(exo, go) else { exo.release(); Sleep.clear() }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    player = uiPlayer
                    useController = !req.isLive
                    keepScreenOn = true
                    setKeepContentOnPlayerReset(true)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    controllerShowTimeoutMs = 4000
                    isFocusable = true
                    isFocusableInTouchMode = true
                    subtitleView?.visibility = View.GONE // los subtítulos los dibuja la app
                    setShowSubtitleButton(true)
                    // Barra de controles: nuestra ruedita (con todas las opciones) y los accesos rápidos elegidos en Ajustes
                    val gear = findViewById<View>(androidx.media3.ui.R.id.exo_settings)
                    val ccBtn = findViewById<View>(androidx.media3.ui.R.id.exo_subtitle)
                    (gear?.parent as? android.view.ViewGroup)?.let { bar ->
                        if (ccBtn != null && ccBtn.parent === bar) bar.removeView(ccBtn)
                        var pos = bar.indexOfChild(gear).coerceAtLeast(0)
                        bar.removeView(gear)
                        fun add(icon: Int, desc: String, onTap: () -> Unit) {
                            val b = android.widget.ImageButton(c, null, 0, androidx.media3.ui.R.style.ExoStyledControls_Button_Bottom)
                            if (firstBarBtn[0] == null) firstBarBtn[0] = b
                            b.setImageResource(icon)
                            b.contentDescription = desc
                            b.setOnClickListener { onTap() }
                            bar.addView(b, pos.coerceAtMost(bar.childCount))
                            pos++
                        }
                        // Audio y subtítulos van juntos en un solo botón y un solo panel
                        if (!dims.tv && (prefs.quick("audio") || prefs.quick("cc"))) add(com.noirplus.tv.R.drawable.ic_cc, "Audio y subtítulos") { openPanel("av") }
                        if (!dims.tv && prefs.quick("subopts")) add(com.noirplus.tv.R.drawable.ic_subtitle_tune, "Opciones de subtítulos") { openPanel("subopts") }
                        if (!dims.tv && prefs.quick("speed")) add(com.noirplus.tv.R.drawable.ic_speed, "Velocidad") { openPanel("speed") }
                        if (!dims.tv && prefs.quick("format")) add(com.noirplus.tv.R.drawable.ic_aspect, "Formato de imagen") {
                            resize = (resize + 1) % ResizeModes.size
                            formatToast++
                        }
                        // La ruedita solo aparece si queda algo dentro (lo que es botón no se repite en ella)
                        if (dims.tv || wheelKeys.any { !prefs.quick(it) } || qualities.size > 1) add(com.noirplus.tv.R.drawable.ic_gear, "Opciones") { openPanel("all") }
                    }
                    // En la tele la barra de progreso no se puede seleccionar con el mando (se avanza con izquierda/derecha)
                    if (dims.tv) findViewById<View>(androidx.media3.ui.R.id.exo_progress)?.apply { isFocusable = false; isFocusableInTouchMode = false }
                    setControllerVisibilityListener(
                        PlayerView.ControllerVisibilityListener { v ->
                            controlsVisible = v == View.VISIBLE
                            if (v != View.VISIBLE) seek[2] = 0L
                        }
                    )
                    if (!dims.tv) {
                        // Gestos: mitad izquierda = brillo, mitad derecha = volumen (arrastrar arriba/abajo)
                        val slop = ViewConfiguration.get(c).scaledTouchSlop * 2
                        var sx = 0f
                        var sy = 0f
                        var mode = 0
                        var start = 0f
                        setOnTouchListener { v, e ->
                            when (e.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    sx = e.x; sy = e.y; mode = 0
                                    false
                                }
                                MotionEvent.ACTION_MOVE -> {
                                    val dy = e.y - sy
                                    if (mode == 0 && abs(dy) > slop && abs(dy) > abs(e.x - sx) * 1.5f) {
                                        mode = if (sx < v.width / 2f) 1 else 2
                                        start = if (mode == 1) brightness() else volume()
                                    }
                                    if (mode != 0) {
                                        applyGesture(mode, start - dy / (v.height * 0.8f))
                                        true
                                    } else {
                                        false
                                    }
                                }
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                    val was = mode != 0
                                    mode = 0
                                    was
                                }
                                else -> false
                            }
                        }
                    }
                    viewRef[0] = this
                    post { requestFocus() }
                }
            },
            update = { v -> v.resizeMode = ResizeModes[resize].first },
            modifier = Modifier.fillMaxSize(),
        )

        // Subtítulos propios (posición, altura, tamaño y fondo según Ajustes)
        if (changes >= 0) {
            SubtitleLayer(
                cues,
                pos = prefs.subPos,
                // Suben para que no los tapen los controles ni las opciones
                offsetDp = prefs.subOffset + if (prefs.subPos != 0) 0 else if (panelOpen && dims.tv) 238 else if (controlsVisible) 60 else 0,
                sizeSp = prefs.subSizeSp,
                box = prefs.subBg == 1,
                font = prefs.subFont,
            )
        }

        // Directo en móvil: tocar = info; arrastrar = brillo / volumen
        if (cur.isLive && !dims.tv) {
            var dMode by remember { mutableIntStateOf(0) }
            var dStart by remember { mutableFloatStateOf(0f) }
            var dAcc by remember { mutableFloatStateOf(0f) }
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures(onTap = { infoVisible = !infoVisible }) }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { o ->
                                dMode = if (o.x < size.width / 2f) 1 else 2
                                dStart = if (dMode == 1) brightness() else volume()
                                dAcc = 0f
                            },
                            onVerticalDrag = { _, dy ->
                                dAcc += dy
                                applyGesture(dMode, dStart - dAcc / (size.height * 0.8f))
                            },
                        )
                    }
            )
        }

        // Indicador de brillo / volumen
        AnimatedVisibility(gesture != 0, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
            Column(
                Modifier.clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 22.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(if (gesture == 1) "Brillo" else "Volumen", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Box(Modifier.padding(top = 10.dp).width(150.dp).height(4.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(gestureLevel).clip(RoundedCornerShape(50)).background(Color.White))
                }
                Text("${(gestureLevel * 100).roundToInt()} %", color = Col.Sub, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }

        AnimatedVisibility(showFormat, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
            Text(
                ResizeModes[resize].second,
                Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 18.dp, vertical = 8.dp),
                color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            )
        }

        // Cuánto se ha avanzado o retrocedido con el mando
        seekLabel?.let { lbl ->
            Text(
                lbl,
                // Por encima de los botones del centro, para no taparlos
                Modifier.align(Alignment.Center).padding(bottom = 170.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 22.dp, vertical = 10.dp),
                color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
            )
        }

        // Número de canal que se está marcando
        (typed.ifEmpty { null } ?: noChannel)?.let { n ->
            Text(n, Modifier.align(Alignment.TopEnd).padding(horizontal = edge, vertical = 30.dp).clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 22.dp, vertical = 10.dp),
                color = Color.White, fontSize = if (typed.isEmpty()) 18.sp else 34.sp, fontWeight = FontWeight.Bold)
        }

        // Saltar intro
        if (showIntro && !controlsVisible) {
            Column(Modifier.align(Alignment.BottomEnd).padding(horizontal = edge, vertical = 40.dp), horizontalAlignment = Alignment.End) {
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White).clickable { skipIntro() }.padding(horizontal = 20.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Saltar intro", color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    if (dims.tv) Text("   OK", color = Color.Black.copy(alpha = 0.55f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Text(if (dims.tv) "Atrás: no en esta serie" else "No en esta serie",
                    Modifier.padding(top = 8.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.55f))
                        .then(if (dims.tv) Modifier else Modifier.clickable { noIntro() }).padding(horizontal = 12.dp, vertical = if (dims.tv) 5.dp else 9.dp),
                    color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
            }
        }

        // Cabecera con título cuando se ven los controles
        val showTop = (!cur.isLive && controlsVisible) || (cur.isLive && infoVisible)
        if (showTop) {
            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)))
                    .padding(horizontal = edge, vertical = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (cur.isLive) "" else cur.title,
                    color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                info?.let { VideoBadges(it, Modifier.padding(start = 16.dp, end = if (speed != 1f) 10.dp else 0.dp)) }
                // Si no va a velocidad normal, se dice: puede que la pusieras otro día
                if (speed != 1f && !cur.isLive) Text(String.format(java.util.Locale("es", "ES"), "%.2f", speed).trimEnd('0').trimEnd(',') + "×",
                    Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.2f)).padding(horizontal = 12.dp, vertical = 4.dp),
                    color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (cur.isLive && !dims.tv) {
                    ActionButton("Formato") {
                        resize = (resize + 1) % ResizeModes.size
                        formatToast++
                    }
                }
            }
        }

        else if (showInfo && !panelOpen && error == null) info?.let { VideoBadges(it, Modifier.align(Alignment.TopEnd).padding(horizontal = edge, vertical = 22.dp)) }

        // Banda de información del canal en directo
        if (cur.isLive && infoVisible) {
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
                    .padding(horizontal = edge, vertical = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val img = channel?.image ?: req.image
                if (img != null) {
                    AsyncImage(model = img, contentDescription = null, contentScale = ContentScale.Fit,
                        modifier = Modifier.size(width = 110.dp, height = 64.dp))
                    Spacer(Modifier.width(18.dp))
                }
                Column {
                    Text(
                        if (channel != null) "${numberOf(index)}   ${channel.name}" else req.title,
                        color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // Qué están dando ahora y después en este canal
                    LiveNow(channel, req.channelNumbers.getOrNull(index))
                    if (dims.tv) {
                        Text(
                            if (channels.size > 1) "0-9  Número   ·   ▲ ▼  Cambiar de canal   ·   ◀  Lista de canales   ·   ▶  Último canal   ·   OK  Mostrar/ocultar   ·   Atrás  Salir" else "Atrás  Salir",
                            color = Col.Sub, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                if (!dims.tv && channels.size > 1) {
                    Spacer(Modifier.weight(1f))
                    ActionButton("☰  Canales") { listOpen = true; infoVisible = false }
                    Spacer(Modifier.width(10.dp))
                    ActionButton("◀  Anterior") { index = (index - 1 + channels.size) % channels.size }
                    Spacer(Modifier.width(10.dp))
                    ActionButton("Siguiente  ▶") { index = (index + 1) % channels.size }
                }
            }
        }

        // Lista de canales a la izquierda: el canal sigue viéndose detrás
        if (listOpen && cur.isLive && channels.size > 1) {
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            val curFr = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                listState.scrollToItem((index - 3).coerceAtLeast(0))
                delay(120)
                runCatching { curFr.requestFocus() }
            }
            // Qué están dando ahora en cada canal (guía de programación)
            LaunchedEffect(Unit) { runCatching { com.noirplus.tv.data.Epg.ensure() } }
            val epgV = com.noirplus.tv.data.Epg.version.intValue
            var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
            LaunchedEffect(Unit) { while (true) { delay(30_000); nowMs = System.currentTimeMillis() } }
            val guide = remember(epgV) { HashMap<String, com.noirplus.tv.data.Epg.Chan?>() }
            fun progOf(ch: com.noirplus.tv.data.Item) = guide.getOrPut(ch.key) {
                com.noirplus.tv.data.LiveIndex.current?.channelOf(ch.key)?.let { com.noirplus.tv.data.Epg.of(it) }
            }?.at(nowMs)
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { listOpen = false } })
            Column(
                Modifier.align(Alignment.CenterStart).fillMaxHeight().width(if (dims.tv) 400.dp else 320.dp)
                    .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.94f), Color.Black.copy(alpha = 0.78f))))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(top = 26.dp, bottom = 14.dp),
            ) {
                val favTick = prefs.changes.intValue
                Text("Canales", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 26.dp))
                Text(if (dims.tv) "OK para ver  ·  ◀ favorito  ·  ▶ o Atrás para cerrar" else "Toca un canal para verlo", color = Col.Sub, fontSize = 12.sp,
                    modifier = Modifier.padding(start = 26.dp, top = 2.dp, bottom = 10.dp))
                androidx.compose.foundation.lazy.LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    items(channels.size) { i ->
                        val ch = channels[i]
                        val sel = i == index
                        val isFav = remember(favTick, ch.key) { prefs.isFavorite(ch.key) }
                        var foc by remember { mutableStateOf(false) }
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(10.dp))
                                .background(when { foc -> Color.White; sel -> Color.White.copy(alpha = 0.12f); else -> Color.Transparent })
                                .then(if (sel) Modifier.focusRequester(curFr) else Modifier)
                                .onFocusChanged { if (it.isFocused) listFocus = i; foc = it.isFocused }
                                .clickable { index = i; listOpen = false }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${numberOf(i)}", color = if (foc) Color.Black else Col.Sub, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.width(42.dp))
                            Box(Modifier.size(width = 46.dp, height = 30.dp), contentAlignment = Alignment.Center) {
                                if (ch.image != null) AsyncImage(model = ch.image, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                            }
                            Spacer(Modifier.width(12.dp))
                            val prog = progOf(ch)
                            Column(Modifier.weight(1f)) {
                                Text(ch.name, color = if (foc) Color.Black else Color.White, fontSize = 15.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (prog != null) {
                                    Text(prog.title, color = if (foc) Color.Black.copy(alpha = 0.7f) else Col.Sub, fontSize = 12.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Box(Modifier.padding(top = 3.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(50))
                                        .background((if (foc) Color.Black else Color.White).copy(alpha = 0.18f))) {
                                        Box(Modifier.fillMaxHeight().fillMaxWidth(prog.progress(nowMs)).background(if (foc) Color.Black else Color(0xFFE8B04F)))
                                    }
                                }
                            }
                            if (isFav) Text("★", color = if (foc) Color(0xFF8A6D00) else Color(0xFFE8B04F), fontSize = 14.sp,
                                modifier = Modifier.padding(start = 8.dp))
                            if (sel) Text("● AHORA", color = if (foc) Color(0xFFC62828) else Color(0xFFFF5252), fontSize = 10.sp,
                                fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }

        if (peek) PeekOverlay(cur, channels, index, ::numberOf,
            onChannel = { index = it; peek = false },
            onEpisode = { playEpisode(it); peek = false },
            onTab = { t -> TvTabs.tab.value = t; TvTabs.shown.value = t; TvTabs.toTop.intValue++; mem.restore = false; while (nav.stack.size > 1) nav.pop() },
            onResume = { peek = false })
        LaunchedEffect(peek) { if (!peek && dims.tv && askResume == 0L) viewRef[0]?.requestFocus() }

        // ¿Seguir viendo? (continuar donde lo dejaste o empezar de cero)
        if (askResume > 0) {
            val at = askResume
            fun go(fromStart: Boolean) {
                if (!fromStart) exo.seekTo(at)
                askResume = 0L
                exo.playWhenReady = true
            }
            val resumeFr = remember { FocusRequester() }
            LaunchedEffect(Unit) { delay(150); runCatching { resumeFr.requestFocus() } }
            androidx.activity.compose.BackHandler { go(false) }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).pointerInput(Unit) { detectTapGestures { } })
            Column(
                Modifier.align(Alignment.Center).padding(24.dp).clip(RoundedCornerShape(16.dp))
                    .background(Col.Surface.copy(alpha = 0.96f)).padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("¿Seguir viendo?", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(cur.title, color = Col.Sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp).widthIn(max = 360.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton("Continuar desde ${clock(at)}", primary = true, focusRequester = resumeFr) { go(false) }
                    ActionButton("Desde el principio") { go(true) }
                    cur.parent?.takeIf { it.startsWith("SERIES:") }?.let { par ->
                        ActionButton("Ir a capítulos") {
                            askResume = 0L
                            exo.pause()
                            nav.pop()
                            nav.push(Screen.Detail(com.noirplus.tv.data.Item(par.removePrefix("SERIES:"), cur.seriesName ?: cur.title.substringBefore(" · "), cur.image, com.noirplus.tv.data.Kind.SERIES)))
                        }
                    }
                }
            }
        }

        // Siguiente episodio
        if (nextCountdown >= 0) {
            val n = nextRequest()
            if (n != null) {
                // "Cancelar" queda seleccionado de entrada: un OK rápido descarta el aviso
                val cancelFr = remember { FocusRequester() }
                LaunchedEffect(Unit) { repeat(3) { delay(150); runCatching { cancelFr.requestFocus() } } }
                // La barra del botón "Ver ahora" se va llenando según corre la cuenta atrás (estilo Netflix)
                val fill by androidx.compose.animation.core.animateFloatAsState(
                    if (nextTotal > 0) (1f - nextCountdown.toFloat() / nextTotal).coerceIn(0f, 1f) else 0f,
                    androidx.compose.animation.core.tween(1000, easing = androidx.compose.animation.core.LinearEasing), label = "nextfill",
                )
                Row(
                    Modifier.align(Alignment.BottomEnd).padding(edge).widthIn(max = if (dims.compact) 420.dp else 520.dp)
                        .clip(RoundedCornerShape(16.dp)).background(Color(0xF0121216)).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Miniatura del próximo episodio
                    Box(Modifier.size(if (dims.compact) 96.dp else 132.dp, if (dims.compact) 54.dp else 74.dp)
                        .clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.06f))) {
                        coil.compose.AsyncImage(n.image, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Column(Modifier.weight(1f)) {
                        Text("A CONTINUACIÓN · ${nextCountdown}s", color = Col.Sub, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                        Text(n.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, lineHeight = 19.sp, modifier = Modifier.padding(top = 3.dp, bottom = 11.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            // "Ver ahora" con barra de progreso que se llena
                            Focusable(shape = RoundedCornerShape(9.dp), focusScale = 1.03f, onClick = { playNext() }) { focused ->
                                Box(
                                    Modifier.height(40.dp).width(if (dims.compact) 140.dp else 170.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (focused) Color.White else Color.White.copy(alpha = 0.16f))
                                        .border(if (focused) 0.dp else 1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(9.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    // la barra que se llena (solo cuando no está enfocado, para que no tape el texto negro)
                                    if (!focused) Box(Modifier.fillMaxHeight().fillMaxWidth(fill).align(Alignment.CenterStart)
                                        .clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.26f)))
                                    Text("▶  Ver ahora", color = if (focused) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            // Descartar: no vuelve hasta que el capítulo termine del todo
                            Focusable(shape = RoundedCornerShape(9.dp), focusScale = 1.03f, focusRequester = cancelFr, onClick = { cancelNext() }) { focused ->
                                Box(
                                    Modifier.height(40.dp).width(if (dims.compact) 108.dp else 120.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (focused) Color.White else Color.White.copy(alpha = 0.10f))
                                        .border(if (focused) 0.dp else 1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(9.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("Cancelar", color = if (focused) Color.Black else Color.White, fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Tele: opciones abajo y centradas, encima del tiempo
        if (panelOpen && dims.tv) {
            LaunchedEffect(Unit) { infoVisible = false; viewRef[0]?.hideController() }
            val items = if (panelLevel == 2) listOf(
                OptItem("delay", "Retardo", null, fmtDelay(sessionDelay), listOf(
                    OptChoice("−0,1 s") { sessionDelay = (sessionDelay - 100).coerceAtLeast(-2000) },
                    OptChoice("Sin retardo", sessionDelay == 0) { sessionDelay = 0 },
                    OptChoice("+0,1 s") { sessionDelay = (sessionDelay + 100).coerceAtMost(2000) })),
                OptItem("pos", "Posición", null, SubPositions[prefs.subPos], SubPositions.mapIndexed { i, n -> OptChoice(n, prefs.subPos == i) { prefs.subPos = i } }),
                OptItem("height", "Altura", null, "${if (prefs.subOffset > 0) "+" else ""}${prefs.subOffset}", listOf(
                    OptChoice("Más abajo") { prefs.subOffset -= 4 },
                    OptChoice("Normal", prefs.subOffset == 0) { prefs.subOffset = 0 },
                    OptChoice("Más arriba") { prefs.subOffset += 4 })),
                OptItem("size", "Tamaño", null, "${prefs.subSizeSp}", listOf(
                    OptChoice("Más pequeño") { prefs.subSizeSp -= 1 },
                    OptChoice("Normal", prefs.subSizeSp == 20) { prefs.subSizeSp = 20 },
                    OptChoice("Más grande") { prefs.subSizeSp += 1 })),
                OptItem("font", "Letra", null, SubFontNames[prefs.subFont], SubFontNames.mapIndexed { i, n -> OptChoice(n, prefs.subFont == i, i) { prefs.subFont = i } }),
                OptItem("bg", "Fondo", null, SubBgs[prefs.subBg], SubBgs.mapIndexed { i, n -> OptChoice(n, prefs.subBg == i) { prefs.subBg = i } }),
            ) else {
                val all = buildList {
                val audio = trackOptions(exo, MC.TRACK_TYPE_AUDIO, tracksTick)
                if (cur.episodes.isNotEmpty() && cur.episodeIndex >= 0) add(OptItem("eps", "Capítulos", com.noirplus.tv.R.drawable.ic_episodes, "", emptyList(),
                    episodes = remember(cur.key, cur.episodes) {
                        cur.episodes.mapIndexed { i, e ->
                            OptEpisode(i, e.season, "${e.number}. ${cleanTitle(e.title, cur.seriesName ?: "")}", e.image ?: req.image, prefs.progress("EP:${e.id}")?.fraction ?: 0f, i == cur.episodeIndex)
                        }
                    }, onEpisode = { i -> panelOpen = false; if (i != cur.episodeIndex) playEpisode(i) }))
                // En cada botón, lo que hay puesto solo si no es lo normal (los valores se ven encima al pasar por él)
                add(OptItem("audio", "Audio", com.noirplus.tv.R.drawable.ic_audio, "",
                    audio.map { t -> OptChoice(t.name, t.on) { t.pick(); t.lang?.let { l -> cur.parent?.let { p -> prefs.setSeriesTrack(p, audio = l) } } } },
                    if (audio.isEmpty()) noTracks(exo, MC.TRACK_TYPE_AUDIO) else null))
                val subs = trackOptions(exo, MC.TRACK_TYPE_TEXT, tracksTick)
                add(OptItem("cc", "Subtítulos", com.noirplus.tv.R.drawable.ic_cc, subs.firstOrNull { it.on }?.name ?: "",
                    if (subs.isEmpty()) emptyList() else buildList {
                        add(OptChoice("Desactivados", subs.none { it.on }) {
                            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, true).build()
                            cur.parent?.let { prefs.setSeriesTrack(it, text = "off") }
                        })
                        subs.forEach { t -> add(OptChoice(t.name, t.on) { t.pick(); t.lang?.let { l -> cur.parent?.let { p -> prefs.setSeriesTrack(p, text = l) } } }) }
                    }, if (subs.isEmpty()) noTracks(exo, MC.TRACK_TYPE_TEXT) else null))
                add(OptItem("subs", "Ajustar subtítulos", com.noirplus.tv.R.drawable.ic_subtitle_tune, "", emptyList(), "Retardo, posición, altura, tamaño, letra y fondo.", open = { panelFrom = panelLevel; panelLevel = 2 }))
                fun x(v: Float) = String.format(java.util.Locale("es", "ES"), "%.2f", v).trimEnd('0').trimEnd(',') + "×"
                // Las cuatro que usa Jonatan. Si con este vídeo hay otra entre 1,20× y 1,30× que va más seguida, también
                // (los de 25 fotogramas, a 1,20×, son 30 justos; los de 24 lo son a 1,25×)
                val smooth = remember(fps) { FrameRate.smooth(FrameRate.modes(activity).map { it.hz }, fps) }
                val speeds = (listOf(0.75f, 1f, 1.25f, 1.5f) + smooth.filter { it in 1.19f..1.31f }).distinct().sorted()
                val best = speeds.filter { it in smooth }
                add(OptItem("speed", "Velocidad", com.noirplus.tv.R.drawable.ic_speed, if (speed == 1f) "" else x(speed),
                    speeds.map { v -> OptChoice(x(v), abs(speed - v) < 0.01f) { speed = v } },
                    if (!prefs.speedOnTv) "Con sonido Dolby, activa antes «Cambiar velocidad en la tele» en Ajustes › Reproducción."
                    else if (best.isNotEmpty() && !cur.isLive) "La imagen va más seguida a " + best.joinToString(" o ") { x(it) } else null))
                // Directo con varias calidades del mismo canal
                if (qualities.size > 1) add(OptItem("quality", "Calidad", com.noirplus.tv.R.drawable.ic_gear, qualities.getOrNull(qIdx)?.let { qualityName(it.name) } ?: "",
                    qualities.mapIndexed { i, q -> OptChoice(qualityName(q.name), i == qIdx) { if (src != null && i != qIdx) { qIdx = i; triedAlt = false; url = src.streamUrl(q) } } }))
                add(OptItem("sleep", "Apagar", com.noirplus.tv.R.drawable.ic_sleep, Sleep.label(), buildList {
                    add(OptChoice("No", Sleep.at.longValue == 0L && !Sleep.atEnd.value) { Sleep.clear() })
                    if (!cur.isLive) add(OptChoice(if (cur.parent != null) "Al acabar el capítulo" else "Al acabar la película", Sleep.atEnd.value) { Sleep.whenEnds() })
                    listOf(30, 60, 90).forEach { m -> add(OptChoice("En $m min", Sleep.at.longValue > 0 && Sleep.minutes == m) { Sleep.inMinutes(m) }) }
                }, if (Sleep.at.longValue > 0 || Sleep.atEnd.value) "El vídeo se parará y la pantalla se quedará en negro." else null))
                val mode = prefs.soundMode
                add(OptItem("sound", "Sonido", com.noirplus.tv.R.drawable.ic_sound, if (mode == 0) "" else SoundMode.names[mode],
                    SoundMode.names.mapIndexed { i, n -> OptChoice(n, i == mode) { prefs.soundMode = i; SoundMode.mode = i } },
                    when (mode) {
                        1 -> "Sube los diálogos y baja un poco lo demás."
                        2 -> "Diálogos claros, y los golpes y la música mucho más bajos."
                        else -> null
                    } ?.let { if (ownSound) it else "$it Si este vídeo suena en Dolby, sal y vuelve a entrar." }))
                cur.parent?.takeIf { !cur.isLive && cur.episodeIndex >= 0 && prefs.introButton }?.let { par ->
                    val off = prefs.introOff(par)
                    add(OptItem("intro", "Saltar intro", com.noirplus.tv.R.drawable.ic_skip, if (off) "No" else "", listOf(
                        OptChoice("Sí, en esta serie", !off) { prefs.setIntroOff(par, false) },
                        OptChoice("No, en esta serie", off) { prefs.setIntroOff(par, true) },
                    ), if (!off && prefs.introOf(par) == null) "Saldrá cuando hayas saltado la misma intro en dos capítulos." else null))
                }
                add(OptItem("format", "Imagen", com.noirplus.tv.R.drawable.ic_aspect, if (resize == 0) "" else ResizeModes[resize].second,
                    ResizeModes.mapIndexed { i, m -> OptChoice(m.second, resize == i) { resize = i } }))
                }
                // Cada cosa, donde se haya elegido en Ajustes › Reproducción
                val more = all.filter { it.key != "quality" && prefs.barPlace(it.key) == 1 }.sortedBy { listOf("sound", "format").indexOf(it.key).let { i -> if (i < 0) 9 else i } }
                if (panelLevel == 1) more else all.filter { it.key == "quality" || prefs.barPlace(it.key) == 0 } +
                    (if (more.isEmpty()) emptyList() else listOf(OptItem("more", "Más", null, "", emptyList(), more.joinToString("  ·  ") { it.label },
                        open = { panelBackTo = null; panelLevel = 1 }, plain = true)))
            }
            OptionStrip(
                if (panelLevel == 2) "Ajustar subtítulos" else if (cur.isLive) channel?.name ?: req.title else cur.title,
                items,
                start = when {
                    panelLevel == 2 -> "delay"
                    panelBackTo != null -> panelBackTo!!
                    panelLevel == 1 -> ""
                    panelSection == "av" || panelSection == "all" -> "audio"
                    else -> panelSection
                },
                level = panelLevel,
                position = { exo.currentPosition }, duration = { if (cur.isLive) 0L else exo.duration },
            ) { panelOpen = false }
        }

        // Móvil. Panel de opciones (compacto): todo desde la ruedita, o una sección desde su acceso rápido
        if (panelOpen && !dims.tv) {
            LaunchedEffect(panelSection) {
                delay(120)
                runCatching { panelFr.requestFocus() }
            }
            val sec = panelSection
            val all = sec == "all"
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)).pointerInput(Unit) { detectTapGestures { panelOpen = false } })
            Column(
                Modifier.align(Alignment.CenterEnd).padding(14.dp).width(300.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Col.Surface.copy(alpha = 0.96f))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    when (sec) {
                        "cc" -> "Subtítulos"
                        "av" -> "Audio y subtítulos"
                        "subopts" -> "Opciones de subtítulos"
                        "audio" -> "Audio"
                        "speed" -> "Velocidad"
                        "format" -> "Formato de imagen"
                        "quality" -> "Calidad"
                        else -> "Opciones"
                    },
                    color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                )
                var first = true
                fun fr(): FocusRequester? = if (first) { first = false; panelFr } else null
                // En la ruedita: solo lo que NO es botón, cada cosa en una sección que se despliega.
                // Desde un botón: directamente esa sección abierta.
                @Composable
                fun section(key: String, label: String): Boolean {
                    // Audio y subtítulos juntos
                    if (sec == "av") {
                        if (key != "audio" && key != "cc") return false
                        Text(label, color = Col.Sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = if (key == "cc") 6.dp else 0.dp))
                        return true
                    }
                    if (!all) return sec == key
                    if (prefs.quick(key)) return false
                    val open = expanded[key] == true
                    PanelHeader(label, open, fr()) { expanded[key] = !open }
                    return open
                }
                if (all && qualities.size <= 1 && wheelKeys.all { prefs.quick(it) }) {
                    Text("Todo está como botón en pantalla. Puedes cambiarlo en Ajustes → Reproductor.", color = Col.Sub, fontSize = 12.sp)
                }
                if (section("audio", "Audio")) {
                    TrackChoices(exo, MC.TRACK_TYPE_AUDIO, tracksTick, allowOff = false, focus = fr()) { l -> cur.parent?.let { prefs.setSeriesTrack(it, audio = l) } }
                }
                if (section("cc", "Subtítulos")) {
                    TrackChoices(exo, MC.TRACK_TYPE_TEXT, tracksTick, allowOff = true, focus = fr()) { l -> cur.parent?.let { prefs.setSeriesTrack(it, text = l ?: "off") } }
                }
                if (section("subopts", "Opciones de subtítulos")) {
                    Text("Retardo", color = Col.Sub, fontSize = 12.sp)
                    MiniStepper(fmtDelay(sessionDelay), "pd", { sessionDelay = (sessionDelay - 100).coerceAtLeast(-2000) },
                        { sessionDelay = (sessionDelay + 100).coerceAtMost(2000) }, focus = fr())
                    Text("Posición", color = Col.Sub, fontSize = 12.sp)
                    Segmented(SubPositions, prefs.subPos, "pp") { prefs.subPos = it }
                    Text("Altura", color = Col.Sub, fontSize = 12.sp)
                    MiniStepper("${if (prefs.subOffset > 0) "+" else ""}${prefs.subOffset}", "ph", { prefs.subOffset -= 4 }, { prefs.subOffset += 4 })
                    Text("Tamaño", color = Col.Sub, fontSize = 12.sp)
                    MiniStepper("${prefs.subSizeSp}", "ps", { prefs.subSizeSp -= 1 }, { prefs.subSizeSp += 1 })
                    Text("Tipografía", color = Col.Sub, fontSize = 12.sp)
                    FontPicker(prefs.subFont, "pf") { prefs.subFont = it }
                    Text("Fondo", color = Col.Sub, fontSize = 12.sp)
                    Segmented(listOf("Sombra", "Caja"), prefs.subBg, "pb") { prefs.subBg = it }
                }
                if (section("speed", "Velocidad")) {
                    // Pasos de 0,05 (1,05 · 1,10 · 1,15 …), entre 0,50× y 2,00×.
                    MiniStepper(String.format(java.util.Locale("es", "ES"), "%.2f×", speed), "sp",
                        { speed = ((speed * 20f).roundToInt() - 1).coerceAtLeast(10) / 20f },
                        { speed = ((speed * 20f).roundToInt() + 1).coerceAtMost(40) / 20f }, focus = fr())
                }
                if (section("format", "Formato de imagen")) {
                    Segmented(ResizeModes.map { it.second }, resize, "pr") { resize = it }
                }
                // Directo con varias calidades del mismo canal
                if (qualities.size > 1 && all) {
                    val open = expanded["quality"] == true
                    PanelHeader("Calidad", open, fr()) { expanded["quality"] = !open }
                    if (open) Segmented(qualities.map { qualityName(it.name) }, qIdx, "pq") { i ->
                        if (src != null && i != qIdx) { qIdx = i; triedAlt = false; url = src.streamUrl(qualities[i]) }
                    }
                }
            }
        }

        // Apagado automático: negro del todo; el texto se va a los pocos segundos para no alumbrar
        if (Sleep.fired.value) {
            var hint by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) { delay(12_000); hint = false }
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                if (hint) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Vídeo parado", color = Color(0xFF8E8E96), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text("OK para seguir  ·  Atrás para salir", color = Color(0xFF6A6A72), fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }

        // Aviso discreto mientras se reintenta un canal cortado (sin tapar la imagen).
        if (reconnecting && error == null) {
            Row(
                Modifier.align(Alignment.TopCenter).padding(top = 22.dp)
                    .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color(0xFFE8B04F))
                Spacer(Modifier.width(10.dp))
                Text("Reconectando…", color = Color.White, fontSize = 13.sp)
            }
        }

        audioNote?.takeIf { error == null }?.let {
            Text(it, color = Color.White, fontSize = 14.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 22.dp, start = 40.dp, end = 40.dp)
                .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.78f)).padding(horizontal = 18.dp, vertical = 10.dp))
        }

        error?.let {
            Column(
                Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.75f)).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(it, color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center)
                Text(
                    if (cur.isLive && channels.size > 1) "Prueba otro canal con ▲ ▼ o pulsa Atrás" else "Pulsa Atrás para volver",
                    color = Col.Sub, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp),
                )
                if (!dims.tv) ActionButton("Volver", modifier = Modifier.padding(top = 12.dp)) { nav.pop() }
            }
        }
    }
}

/**
 * Reproductor ajustado para la mejor calidad posible sin sobrecargar la TV:
 * - Empieza con una estimación de ancho de banda alta (arranca en buena calidad en HLS adaptativo).
 * - Búfer moderado: arranque rápido y pocos cortes sin gastar memoria de más.
 * - Si un decodificador por hardware falla, prueba otro automáticamente.
 * - Audio y subtítulos en español por defecto si el contenido los tiene.
 * - Subtítulos con retardo ajustable (NoirRenderersFactory).
 */
@OptIn(UnstableApi::class)
private fun buildPlayer(ctx: Context, live: Boolean): ExoPlayer {
    val http = DefaultHttpDataSource.Factory()
        .setUserAgent(Http.UA)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(20_000)
    // setEnableAudioTrackPlaybackParams aplica la velocidad por la pista de audio del hardware. En la tele
    // (Fire TV y similares) esa ruta da problemas de audio/arranque y la velocidad ya está desactivada,
    // así que solo se activa en móvil/tablet, donde sí se usa el cambio de velocidad.
    val onTv = isTvDevice(ctx)
    // En la tele, si el usuario activó "velocidad en la tele", se fuerza audio PCM para que el cambio de
    // velocidad (Sonic) funcione aunque la peli lleve audio Dolby (que iría en passthrough y no se podría acelerar).
    // Igual con «Voces claras» o «Modo noche».
    val forcePcm = onTv && runCatching { com.noirplus.tv.data.Repo.prefs.let { it.speedOnTv || it.soundMode != 0 } }.getOrDefault(false)
    val renderers = NoirRenderersFactory(ctx, forcePcm).setEnableDecoderFallback(true).setEnableAudioTrackPlaybackParams(!onTv)
        // Dolby y DTS: primero el aparato (o el equipo de sonido); si no puede, los descodifica la app
        // (con la velocidad de la tele activada, siempre la app, para que el sonido se pueda acelerar)
        .setExtensionRendererMode(if (forcePcm) androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            else androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
    // En la tele (Fire Stick) arrancar suponiendo una conexión muy alta elige una versión que el aparato
    // no mueve bien: se parte de una estimación más prudente para que enganche antes y corte menos.
    val bandwidth = DefaultBandwidthMeter.Builder(ctx).setInitialBitrateEstimate(if (onTv) 6_000_000L else 12_000_000L).build()
    // Reserva de vídeo (colchón). Subida bastante para que en directo NO se pare: el aparato lee más por
    // delante (minBuffer) y, sobre todo, al reanudar tras un corte espera un colchón de verdad (antes 2,5s,
    // que hacía que se volviera a parar enseguida). En la tele (Fire Stick) un poco más, por si la red fluctúa.
    val lvl = runCatching { com.noirplus.tv.data.Repo.prefs.bufferLevel }.getOrDefault("normal")
    val tvB = if (onTv) 10_000 else 0  // margen extra en televisión
    val load = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            // minBufferMs: cuánto mantiene leído por delante
            (when (lvl) { "max" -> if (live) 45_000 else 60_000; "grande" -> if (live) 30_000 else 40_000; else -> if (live) 20_000 else 25_000 }) + tvB,
            // maxBufferMs: tope de lectura anticipada
            (when (lvl) { "max" -> if (live) 120_000 else 180_000; "grande" -> if (live) 80_000 else 120_000; else -> if (live) 50_000 else 90_000 }) + tvB,
            // bufferForPlaybackMs: colchón para empezar
            when (lvl) { "max" -> 4_000; "grande" -> 3_000; else -> 2_500 },
            // bufferForPlaybackAfterRebufferMs: colchón antes de reanudar tras un corte (clave para que no se repita)
            when (lvl) { "max" -> 12_000; "grande" -> 9_000; else -> 6_000 },
        )
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()
    val audioAttrs = AudioAttributes.Builder()
        .setUsage(MC.USAGE_MEDIA)
        .setContentType(MC.AUDIO_CONTENT_TYPE_MOVIE)
        .build()
    val player = ExoPlayer.Builder(ctx, renderers)
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, http)))
        .setBandwidthMeter(bandwidth)
        .setLoadControl(load)
        .setAudioAttributes(audioAttrs, true)
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()
    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
        .setPreferredAudioLanguages("es", "spa", "cat")
        .setPreferredTextLanguages("es", "spa")
        .setSelectUndeterminedTextLanguage(true)
        // Subtítulos desactivados al empezar (se activan desde Subtítulos)
        .setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, true)
        .build()
    player.videoScalingMode = MC.VIDEO_SCALING_MODE_SCALE_TO_FIT
    return player
}

/** Opciones que pueden ir como botón en pantalla o dentro de la ruedita. */
val QuickKeys = listOf("audio", "cc", "subopts", "speed", "format")

/** Cabecera de sección de la ruedita: se pulsa para desplegar o recoger. */
@Composable
private fun PanelHeader(label: String, open: Boolean, focus: FocusRequester?, onClick: () -> Unit) {
    val rot by androidx.compose.animation.core.animateFloatAsState(if (open) 90f else 0f, label = "chev")
    Focusable(Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), focusScale = 1f, focusRequester = focus, onClick = onClick) { f ->
        Row(
            Modifier.fillMaxWidth().background(if (f) Color.White else Color.White.copy(alpha = 0.06f)).padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = if (f) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text("›", color = if (f) Color.Black else Col.Sub, fontSize = 18.sp, modifier = Modifier.graphicsLayer { rotationZ = rot })
        }
    }
}

@Composable
private fun PanelLabel(t: String) {
    Text(t.uppercase(), color = Col.Sub, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
        modifier = Modifier.padding(top = 6.dp))
}

/** Nombre legible de una pista: etiqueta, idioma y canales (5.1…). */
private fun trackName(f: androidx.media3.common.Format, i: Int): String {
    val lang = f.language?.takeIf { it.isNotBlank() && it != "und" }?.let {
        java.util.Locale.forLanguageTag(it).getDisplayLanguage(java.util.Locale("es", "ES")).replaceFirstChar { c -> c.titlecase() }
    }
    val label = f.label?.takeIf { it.isNotBlank() }
    val base = listOfNotNull(label, lang?.takeIf { label == null || !label.contains(it, true) }).joinToString(" · ").ifBlank { "Pista ${i + 1}" }
    val ch = when (f.channelCount) {
        6 -> " (5.1)"
        8 -> " (7.1)"
        2 -> ""
        else -> ""
    }
    return base + ch
}

/** Lista de pistas (subtítulos o audio) del vídeo actual, con la elegida marcada. */
@OptIn(UnstableApi::class)
@Composable
private fun TrackChoices(exo: ExoPlayer, type: Int, tick: Int, allowOff: Boolean, focus: FocusRequester?, onPick: (String?) -> Unit = {}) {
    val options = trackOptions(exo, type, tick)
    if (options.isEmpty()) {
        Text(noTracks(exo, type), color = Col.Sub, fontSize = 12.sp)
        return
    }
    var first = focus
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (allowOff) {
            TrackRow("Desactivados", selected = options.none { it.on }, focus = first.also { first = null }) {
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, true).build()
                onPick(null)
            }
        }
        options.forEach { t ->
            TrackRow(t.name, selected = t.on, focus = first.also { first = null }) { t.pick(); t.lang?.let { onPick(it) } }
        }
    }
}

/** Una pista de audio o de subtítulos que se puede poner. */
private class TrackOpt(val name: String, val on: Boolean, val lang: String?, val pick: () -> Unit)

@OptIn(UnstableApi::class)
@Composable
private fun trackOptions(exo: ExoPlayer, type: Int, tick: Int): List<TrackOpt> = remember(tick, type) {
    val disabled = exo.trackSelectionParameters.disabledTrackTypes.contains(type)
    buildList {
        exo.currentTracks.groups.filter { it.type == type }.forEach { g ->
            for (i in 0 until g.length) if (g.isTrackSupported(i)) add(TrackOpt(
                trackName(g.getTrackFormat(i), size), !disabled && g.isTrackSelected(i),
                g.getTrackFormat(i).language?.takeIf { it.isNotBlank() && it != "und" },
            ) {
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(type, false)
                    .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, i))
                    .build()
            })
        }
    }
}

/** Por qué no hay nada que elegir. */
@OptIn(UnstableApi::class)
private fun noTracks(exo: ExoPlayer, type: Int): String {
    val g = exo.currentTracks.groups.firstOrNull { it.type == type }
    return if (type == MC.TRACK_TYPE_TEXT) "Este vídeo no trae subtítulos."
        else if (g != null) "Este aparato no admite el sonido de este vídeo (${audioCodecName(g.getTrackFormat(0).sampleMimeType)})."
        else "Este vídeo no trae sonido."
}

@Composable
private fun TrackRow(name: String, selected: Boolean, focus: FocusRequester?, onClick: () -> Unit) {
    Focusable(Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), focusScale = 1f, focusRequester = focus, onClick = onClick) { f ->
        Row(
            Modifier.fillMaxWidth().background(if (f) Color.White else Color.Transparent).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (selected) "✓" else "", color = if (f) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.width(20.dp))
            Text(name, color = if (f) Color.Black else Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}


/** Nombre corto de la calidad de un canal (por su nombre en la lista). */
private fun qualityName(name: String): String {
    val n = name.lowercase()
    return when {
        Regex("""(?<![a-z\d])(4k|uhd)(?![a-z\d])|ᵁᴴᴰ""").containsMatchIn(n) -> "4K"
        Regex("""(?<![a-z\d])(fhd|1080[pi]?)(?![a-z\d])|ᶠᴴᴰ""").containsMatchIn(n) -> "FHD"
        Regex("""(?<![a-z\d])(sd|576p|low)(?![a-z\d])|ˢᴰ""").containsMatchIn(n) -> "SD"
        else -> "HD"
    }
}


/** Código HTTP que devolvió el servidor, si el fallo es de ese tipo. */
private fun httpCode(e: PlaybackException): Int? {
    var c: Throwable? = e
    while (c != null) {
        if (c is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) return c.responseCode
        c = c.cause
    }
    return null
}

/** Mensaje entendible para el error de reproducción. */
private fun playError(e: PlaybackException): String {
    val code = httpCode(e) ?: return "No se ha podido reproducir este contenido.\n(${e.errorCodeName})"
    val why = when (code) {
        401, 403 -> "El proveedor rechaza la cuenta (caducada, bloqueada o en uso en otro sitio)."
        404, 410 -> "El proveedor ya no tiene este contenido."
        429, 456, 458, 509 -> "Has llegado al máximo de conexiones a la vez. Cierra la app en otro aparato y vuelve a probar."
        in 500..599 -> "El servidor del proveedor está fallando ahora mismo. Prueba en unos minutos."
        else -> "El servidor del proveedor no deja reproducirlo."
    }
    return "$why\n(Error $code)"
}


/** Velocidades del avance continuo de la tele (segundos por cada segundo). */
private val SCAN_STEPS = longArrayOf(10, 20, 50, 100, 200, 300)


/** Tiempo como 12:34 o 1:02:03. */
private fun clock(ms: Long): String {
    val t = ms / 1000
    return if (t >= 3600) String.format("%d:%02d:%02d", t / 3600, (t % 3600) / 60, t % 60)
    else String.format("%d:%02d", t / 60, t % 60)
}

/** Programa de ahora (con su barrita) y el siguiente, en la banda del directo. */
@Composable
private fun LiveNow(channel: com.noirplus.tv.data.Item?, dial: Int?) {
    LaunchedEffect(Unit) { runCatching { com.noirplus.tv.data.Epg.ensure() } }
    val v = com.noirplus.tv.data.Epg.version.intValue
    val now = remember(channel?.key) { System.currentTimeMillis() }
    val guide = remember(channel?.key, v) {
        channel?.let { com.noirplus.tv.data.LiveIndex.current?.channelOf(it.key) }
            ?.let { com.noirplus.tv.data.Epg.of(it, dial?.let { d -> com.noirplus.tv.data.MovistarDial.names(d) } ?: emptyList()) }
    } ?: return
    val prog = guide.at(now) ?: return
    val fmt = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale("es", "ES")) }
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${fmt.format(java.util.Date(prog.start))}  ${prog.title}", color = Color.White, fontSize = 16.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 520.dp))
        Box(Modifier.padding(start = 14.dp).width(110.dp).height(3.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.25f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(prog.progress(now)).background(Color.White))
        }
    }
    guide.next(now)?.let {
        Text("Después, ${fmt.format(java.util.Date(it.start))}  ${it.title}", color = Col.Sub, fontSize = 13.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}
