package com.noirplus.tv.ui

import android.app.Activity
import android.media.MediaFormat
import android.os.Build
import android.view.Display
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.NalUnitUtil
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import com.noirplus.tv.data.PlayRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** El vídeo de prueba que lleva la app: ni se guarda por dónde vas ni cuenta para las recomendaciones. */
internal val PlayRequest.isTest get() = key.startsWith("PRUEBA:")
internal fun hdrTest() = PlayRequest(url = "asset:///prueba-hdr10.mp4", title = "Vídeo de prueba HDR10", key = "PRUEBA:hdr10", image = null, isLive = false)

/** Qué trae de verdad un vídeo (según el archivo, no según el nombre que le pone el proveedor) y si la pantalla puede con ello. */
@OptIn(UnstableApi::class)
internal object VideoInfo {
    const val DOLBY = "Dolby Vision"

    /** [hdr] = «HDR10», «HLG», «Dolby Vision»… o null si es imagen normal; [rest] = resolución y sonido. */
    data class Info(val hdr: String?, val rest: List<String>, val baseless: Boolean)

    private fun track(t: Tracks, type: Int): Format? {
        val g = t.groups.filter { it.type == type && it.length > 0 }.let { l -> l.firstOrNull { it.isSelected } ?: l.firstOrNull() } ?: return null
        return g.getTrackFormat((0 until g.length).firstOrNull { g.isTrackSelected(it) } ?: 0)
    }

    private fun isDolby(f: Format) = f.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION ||
        Regex("""^(dvh1|dvhe|dva1|dvav|dav1)\b""", RegexOption.IGNORE_CASE).containsMatchIn(f.codecs ?: "")

    private fun transfer(t: Int?) = when (t) { C.COLOR_TRANSFER_ST2084 -> "HDR10"; C.COLOR_TRANSFER_HLG -> "HLG"; else -> null }

    /** Muchos .mkv no dicen el HDR en su ficha, pero el propio vídeo (HEVC) sí lo lleva escrito en su cabecera. */
    private fun fromHeader(f: Format): String? = if (f.sampleMimeType != MimeTypes.VIDEO_H265) null else runCatching {
        f.initializationData.firstNotNullOfOrNull { b ->
            val marks = BooleanArray(3)
            val at = ArrayList<Int>()
            var i = NalUnitUtil.findNalUnit(b, 0, b.size, marks)
            while (i < b.size) { at += i; NalUnitUtil.clearPrefixFlags(marks); i = NalUnitUtil.findNalUnit(b, i + 3, b.size, marks) }
            at.withIndex().firstOrNull { (_, o) -> o + 5 < b.size && NalUnitUtil.getH265NalUnitType(b, o) == NalUnitUtil.H265_NAL_UNIT_TYPE_SPS }?.let { (n, o) ->
                transfer(NalUnitUtil.parseH265SpsNalUnit(b, o + 3, at.getOrElse(n + 1) { b.size }, null).colorTransfer)
            }
        }
    }.getOrNull()

    fun of(tracks: Tracks, seen: String?): Info? {
        val v = track(tracks, C.TRACK_TYPE_VIDEO) ?: return null
        val a = track(tracks, C.TRACK_TYPE_AUDIO)
        val size = when {
            v.width >= 3200 || v.height >= 1800 -> "4K"
            v.width >= 2400 || v.height >= 1300 -> "1440p"
            v.width >= 1700 || v.height >= 1000 -> "1080p"
            v.width >= 1200 || v.height >= 700 -> "720p"
            v.width > 0 -> "SD"
            else -> null
        }
        val known = setOf("audio/ac3", "audio/eac3", "audio/eac3-joc", "audio/true-hd", "audio/ac4")
        val sound = when {
            a == null -> null
            a.sampleMimeType in known || a.sampleMimeType.orEmpty().startsWith("audio/vnd.dts") -> audioCodecName(a.sampleMimeType)
            a.channelCount >= 6 -> if (a.channelCount >= 8) "7.1" else "5.1"
            else -> null
        }
        val dolby = isDolby(v)
        // Perfil 5: solo trae Dolby Vision; los demás llevan debajo una imagen que entiende cualquier tele
        return Info(if (dolby) DOLBY else transfer(v.colorInfo?.colorTransfer) ?: fromHeader(v) ?: seen, listOfNotNull(size, sound),
            dolby && Regex("""\.05\b""").containsMatchIn(v.codecs ?: ""))
    }

    /** Hay archivos que no lo dicen en la cabecera: se mira en la imagen ya descodificada. */
    suspend fun look(exo: ExoPlayer): String? = FrameRate.listening.withLock {
        val got = CompletableDeferred<String?>()
        val l = VideoFrameMetadataListener { _, _, _, mf ->
            if (mf != null && Build.VERSION.SDK_INT >= 24 && mf.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) got.complete(transfer(mf.getInteger(MediaFormat.KEY_COLOR_TRANSFER)))
        }
        exo.setVideoFrameMetadataListener(l)
        try { withTimeoutOrNull(3000) { got.await() } } finally { exo.clearVideoFrameMetadataListener(l) }
    }

    /** Formatos que la pantalla dice admitir. null = este Android no lo dice. */
    @Suppress("DEPRECATION")
    fun screen(activity: Activity?): Set<String>? {
        if (Build.VERSION.SDK_INT < 24) return null
        val d = activity?.window?.decorView?.display ?: return null
        val types = runCatching { d.hdrCapabilities?.supportedHdrTypes?.toList() }.getOrNull() ?: return emptySet()
        return types.mapNotNull {
            when (it) {
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> DOLBY
                Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
                4 -> "HDR10+"
                Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
                else -> null
            }
        }.toSet()
    }

    fun screenText(activity: Activity?): String {
        val s = screen(activity) ?: return "Este aparato no dice qué formatos admite."
        val l = listOf(DOLBY, "HDR10+", "HDR10", "HLG").filter { it in s }
        return if (l.isEmpty()) "Según Android, esta pantalla no admite HDR." else "Esta pantalla admite: ${l.joinToString(", ")}."
    }

    /** Aviso si la pantalla no puede con el formato del vídeo. */
    fun warning(i: Info, screen: Set<String>?): String? {
        val hdr = i.hdr ?: return null
        if (screen == null || hdr in screen || (hdr == "HDR10" && "HDR10+" in screen)) return null
        return when {
            hdr != DOLBY -> "Esta tele no admite $hdr: el vídeo puede verse con los colores apagados."
            i.baseless -> "Esta tele no admite Dolby Vision y este vídeo no trae otra versión: los colores pueden salir verdes o morados."
            "HDR10" in screen -> "Esta tele no admite Dolby Vision: lo verás en HDR."
            else -> "Esta tele no admite Dolby Vision ni HDR: los colores pueden verse apagados."
        }
    }
}

/** «4K · Dolby Vision · Dolby Atmos». Lo del HDR va en blanco para que se vea de un vistazo. */
@Composable
internal fun VideoBadges(i: VideoInfo.Info, modifier: Modifier = Modifier) {
    val size = i.rest.take(1).filter { it == "4K" || it == "SD" || it.endsWith("p") }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        size.forEach { Badge(it, false) }
        i.hdr?.let { Badge(it, true) }
        i.rest.drop(size.size).forEach { Badge(it, false) }
    }
}

@Composable
private fun Badge(text: String, strong: Boolean) = Text(text,
    Modifier.clip(RoundedCornerShape(6.dp)).background(if (strong) Color.White else Color.Black.copy(alpha = 0.55f)).padding(horizontal = 9.dp, vertical = 4.dp),
    color = if (strong) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
