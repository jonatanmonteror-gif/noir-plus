package com.noirplus.tv.ui

import android.app.Activity
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Tele: pone la pantalla a los fotogramas de la película (24, 25…) para que los movimientos de cámara vayan seguidos.
 * A 60 Hz, una película de 24 repite unos fotogramas más que otros y se notan tironcitos.
 * No cambia la resolución, y si la tele no tiene un modo que encaje, no hace nada.
 */
@OptIn(UnstableApi::class)
object FrameRate {
    private val standard = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)

    private fun snap(f: Float): Float? = standard.minByOrNull { abs(it - f) }?.takeIf { abs(it - f) / it < 0.01f }

    /** Cuánto se aparta [hz] de un múltiplo exacto de [fps] (0 = clavado). */
    private fun off(hz: Float, fps: Float): Float {
        val k = (hz / fps).roundToInt()
        return if (k < 1) 1f else abs(hz - fps * k) / (fps * k)
    }

    class Mode(val id: Int, val hz: Float)

    private const val OK = 0.0015f // 23,976 y 24 se dan por iguales: como mucho, un fotograma repetido cada 40 segundos

    /**
     * El modo que mejor encaja, o null si el actual ya vale o no hay ninguno.
     * Con la velocidad cambiada, el vídeo lleva otros fotogramas por segundo (24 a 1,20× son 28,8). Si la pantalla se
     * quedara a 24, se perdería uno de cada seis y la imagen iría a trompicones: si ninguno encaja justo, el más rápido.
     */
    fun choose(modes: List<Mode>, current: Mode, fps: Float, speed: Float = 1f): Mode? {
        val real = fps * speed
        val fast = abs(speed - 1f) > 0.001f
        val top = if (fast) 145f else 121f
        if (off(current.hz, real) < OK) return null
        // Entre los que valen, el de más frecuencia hasta 120 (los menús siguen yendo fluidos) y, a igualdad, el más exacto
        return modes.filter { it.hz < top && off(it.hz, real) < OK }
            .sortedWith(compareByDescending<Mode> { it.hz.roundToInt() }.thenBy { off(it.hz, real) }).firstOrNull()
            ?: if (fast) modes.filter { it.hz < top }.maxByOrNull { it.hz }?.takeIf { it.hz > current.hz + 1f } else null
    }

    /** Velocidades (de 0,05 en 0,05) a las que cada fotograma dura lo mismo en esta pantalla: las que se ven seguidas. */
    fun smooth(hz: List<Float>, fps: Float): List<Float> =
        if (fps < 10f) emptyList() else (15..40).map { it / 20f }.filter { v -> v != 1f && hz.any { it < 145f && off(it, fps * v) < OK } }

    /** Los modos de la pantalla con la resolución que hay puesta. */
    fun modes(activity: Activity?): List<Mode> {
        if (activity == null || Build.VERSION.SDK_INT < 23) return emptyList()
        val d = activity.window?.decorView?.display ?: return emptyList()
        val cur = d.mode
        return d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }.map { Mode(it.modeId, it.refreshRate) }
    }

    /** El reproductor solo deja un oyente de fotogramas a la vez. */
    val listening = kotlinx.coroutines.sync.Mutex()

    /** Fotogramas por segundo del vídeo: los que dice el archivo o, si no los dice, medidos en los primeros segundos. */
    suspend fun detect(exo: ExoPlayer): Float? {
        var tries = 0
        while (exo.videoFormat == null) { if (tries++ > 300) return null; delay(100) }
        exo.videoFormat?.frameRate?.takeIf { it > 10f }?.let { snap(it) }?.let { return it }
        val lock = Any()
        var last = 0L; var sum = 0L; var n = 0
        val listener = VideoFrameMetadataListener { ptsUs, _, _, _ ->
            synchronized(lock) {
                val gap = ptsUs - last
                if (last > 0 && gap in 10_000L..60_000L) { sum += gap; n++ }
                last = ptsUs
            }
        }
        listening.lock()
        exo.setVideoFrameMetadataListener(listener)
        try {
            while (synchronized(lock) { n } < 60) delay(200)
        } finally {
            exo.clearVideoFrameMetadataListener(listener)
            listening.unlock()
        }
        return synchronized(lock) { snap(1_000_000f * n / sum) }
    }

    /** Pone la pantalla al modo que mejor va con un vídeo de [fps] fotogramas a la velocidad [speed]. */
    suspend fun match(activity: Activity?, exo: ExoPlayer, fps: Float, speed: Float) {
        if (activity == null || Build.VERSION.SDK_INT < 23) return
        val window = activity.window ?: return
        val display = window.decorView.display ?: return
        val same = modes(activity)
        if (same.size < 2) return
        val now = display.mode
        val to = choose(same, Mode(now.modeId, now.refreshRate), fps, speed) ?: return
        // Se para un momento mientras la pantalla cambia, para no perderse el principio
        val playing = exo.playWhenReady
        exo.playWhenReady = false
        try {
            window.attributes = window.attributes.apply { preferredDisplayModeId = to.id }
            var waited = 0
            while (display.mode.modeId != to.id && waited < 3000) { delay(100); waited += 100 }
            delay(700)
        } finally {
            if (playing) exo.playWhenReady = true
        }
    }

    /** Cuánto dura en pantalla cada fotograma, en milésimas, durante [ms] (para el registro: con todos iguales, va seguido). */
    suspend fun gaps(exo: ExoPlayer, ms: Long): Map<Int, Int> {
        val out = java.util.concurrent.ConcurrentHashMap<Int, Int>()
        var last = 0L
        val listener = VideoFrameMetadataListener { _, releaseNs, _, _ ->
            if (last > 0) { val g = ((releaseNs - last) / 1_000_000f).roundToInt(); out[g] = (out[g] ?: 0) + 1 }
            last = releaseNs
        }
        exo.setVideoFrameMetadataListener(listener)
        try { delay(ms) } finally { exo.clearVideoFrameMetadataListener(listener) }
        return out.toSortedMap()
    }

    /** Al salir del reproductor, la pantalla vuelve a como estaba. */
    fun reset(activity: Activity?) {
        if (activity == null || Build.VERSION.SDK_INT < 23) return
        val w = activity.window ?: return
        if (w.attributes.preferredDisplayModeId != 0) w.attributes = w.attributes.apply { preferredDisplayModeId = 0 }
    }
}

/** Nombre corto de un formato de audio, para los avisos. */
internal fun audioCodecName(mime: String?): String = when (mime) {
    "audio/vnd.dts" -> "DTS"
    "audio/vnd.dts.hd", "audio/vnd.dts.hd;profile=lbr", "audio/vnd.dts.uhd;profile=p2" -> "DTS-HD"
    "audio/ac3" -> "Dolby Digital"
    "audio/eac3" -> "Dolby Digital+"
    "audio/eac3-joc" -> "Dolby Atmos"
    "audio/true-hd" -> "Dolby TrueHD"
    "audio/ac4" -> "Dolby AC-4"
    else -> mime?.substringAfter('/')?.uppercase() ?: "desconocido"
}
