package com.noirplus.tv.ui

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.text.TextOutput
import java.util.Locale

/** Retardo de subtítulos activo (µs). Positivo = salen más tarde. */
object SubtitleClock {
    @Volatile
    var delayUs: Long = 0L
}

/**
 * Envuelve el renderizador de subtítulos y le da una "hora" desplazada:
 * así los subtítulos (incrustados o externos) salen antes o después que la imagen.
 */
@UnstableApi
class DelayedTextRenderer(private val inner: Renderer) : Renderer by inner {
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        inner.render(positionUs - SubtitleClock.delayUs, elapsedRealtimeUs)
    }
}

@OptIn(UnstableApi::class)
class NoirRenderersFactory(ctx: Context, private val forcePcm: Boolean = false) : DefaultRenderersFactory(ctx) {
    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>,
    ) {
        val tmp = ArrayList<Renderer>()
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, tmp)
        tmp.forEach { out.add(DelayedTextRenderer(it)) }
    }

    // Cuando forcePcm está activo (velocidad en la tele), se obliga a decodificar el audio a PCM
    // en vez de enviarlo en passthrough (Dolby). Así el cambio de velocidad (Sonic) sí se aplica.
    // Ojo: sin pasarle el contexto. Con él, Media3 no hace caso de estas capacidades, usa las del aparato y el
    // Dolby seguía saliendo tal cual: por eso la velocidad no cambiaba en la tele.
    @Suppress("DEPRECATION")
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): androidx.media3.exoplayer.audio.AudioSink? {
        val b = if (forcePcm) androidx.media3.exoplayer.audio.DefaultAudioSink.Builder()
                .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
            else androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
        return b.setAudioProcessors(arrayOf(VoiceProcessor())) // voces claras y modo noche
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
    }
}

fun fmtDelay(ms: Int): String =
    (if (ms > 0) "+" else if (ms < 0) "−" else "") + String.format(Locale("es", "ES"), "%.1f s", kotlin.math.abs(ms) / 1000f)

val SubPositions = listOf("Abajo", "Centro", "Arriba")
val SubFontNames = listOf("Inter", "Sistema", "Clásica", "Playfair", "Mono")
fun subFontFamily(i: Int): androidx.compose.ui.text.font.FontFamily = when (i) {
    1 -> androidx.compose.ui.text.font.FontFamily.SansSerif
    2 -> androidx.compose.ui.text.font.FontFamily.Serif
    3 -> Playfair
    4 -> androidx.compose.ui.text.font.FontFamily.Monospace
    else -> Inter
}
val SubBgs = listOf("Sombra", "Caja")

/** Subtítulos dibujados por la app: posición, altura, tamaño y fondo configurables. */
@Composable
fun BoxScope.SubtitleLayer(cues: List<Cue>, pos: Int, offsetDp: Int, sizeSp: Int, box: Boolean, font: Int = 0, preview: Boolean = false) {
    if (cues.isEmpty()) return
    val fs = if (preview) (sizeSp * 0.7f).toInt() else sizeSp
    val margin = if (preview) 10 else 34
    val align = when (pos) {
        2 -> Alignment.TopCenter
        1 -> Alignment.Center
        else -> Alignment.BottomCenter
    }
    val mod = when (pos) {
        2 -> Modifier.padding(top = (margin - offsetDp).coerceAtLeast(0).dp)
        1 -> Modifier.offset(y = (-offsetDp).dp)
        else -> Modifier.padding(bottom = (margin + offsetDp).coerceAtLeast(0).dp)
    }
    Column(
        Modifier.align(align).then(mod).fillMaxWidth().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        cues.forEach { cue ->
            val bmp = cue.bitmap
            val txt = cue.text?.toString()?.trim()
            when {
                bmp != null -> Image(bmp.asImageBitmap(), null, Modifier.fillMaxWidth(if (cue.size > 0f && cue.size <= 1f) cue.size else 0.6f))
                !txt.isNullOrEmpty() -> Text(
                    txt,
                    Modifier
                        .widthIn(max = 900.dp)
                        .then(if (box) Modifier.clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.62f)).padding(horizontal = 10.dp, vertical = 3.dp) else Modifier),
                    style = TextStyle(
                        color = Color.White,
                        fontSize = fs.sp,
                        lineHeight = (fs * 1.25f).sp,
                        fontFamily = subFontFamily(font),
                        fontWeight = if (font == 4) FontWeight.Normal else FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        shadow = if (box) null else Shadow(Color.Black.copy(alpha = 0.95f), Offset(0f, 2f), 8f),
                    ),
                )
            }
        }
    }
}

/** Vista previa para Ajustes → Subtítulos. */
@Composable
fun SubtitlePreview(pos: Int, offsetDp: Int, sizeSp: Int, box: Boolean, font: Int, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).background(
            androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF2B3440), Color(0xFF1A1A1F), Color(0xFF3A2E28)))
        )
    ) {
        Text("Vista previa", Modifier.align(Alignment.TopStart).padding(8.dp), color = Color.White.copy(alpha = 0.35f), fontSize = 10.sp)
        val cue = Cue.Builder().setText("Así se verán los subtítulos.").build()
        SubtitleLayer(listOf(cue), pos, offsetDp, sizeSp, box, font, preview = true)
    }
}

/** Fila de ajuste: en móvil el control va debajo del título; en TV/tablet, a la derecha. */
@Composable
fun SettingRow(label: String, note: String? = null, control: @Composable () -> Unit) {
    val compact = LocalDims.current.compact
    if (LocalDims.current.tv) {
        TvDivider()
        // La fila entera cuenta para el mando y pasa el foco a su control: así arriba / abajo no se salta ninguna
        val inner = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
        var onRow by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        // Con el foco dentro, la fila deja de contar: si no, Atrás se quedaba en ella (Compose sube al padre enfocable)
        var inside by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(onRow) { if (onRow) runCatching { inner.requestFocus() } }
        Row(Modifier.fillMaxWidth().onFocusChanged { onRow = it.isFocused }.focusProperties { canFocus = !inside }.focusable()
            .heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 18.dp)) {
                Text(label, color = Col.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                note?.let { Text(it, color = Color(0xFFA0A0A8), fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp)) }
            }
            Box(Modifier.widthIn(max = 440.dp).focusRequester(inner).onFocusChanged { inside = it.hasFocus }.focusGroup()) { control() }
        }
        return
    }
    if (compact) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, color = Col.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            control()
            note?.let { Text(it, color = Col.Sub, fontSize = 11.sp, lineHeight = 15.sp) }
        }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) {
                Text(label, color = Col.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                note?.let { Text(it, color = Col.Sub, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 2.dp)) }
            }
            Box(Modifier.widthIn(max = 340.dp)) { control() }
        }
    }
}

/** Control segmentado (tipo iOS): opciones excluyentes en una cápsula. */
@Composable
fun Segmented(options: List<String>, selected: Int, keyPrefix: String, onSelect: (Int) -> Unit) {
    val tv = LocalDims.current.tv
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Col.Bg.copy(alpha = 0.55f)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEachIndexed { i, o ->
            val sel = i == selected
            Focusable(Modifier.weight(1f), key = "$keyPrefix-$i", shape = RoundedCornerShape(8.dp), focusScale = 1f,
                onClick = { onSelect(i) }) { focused ->
                Text(
                    o,
                    Modifier.fillMaxWidth()
                        .background(
                            when {
                                tv && focused -> Color.White
                                tv && sel -> Color.White.copy(alpha = 0.34f)
                                sel -> Color.White
                                focused -> Color.White.copy(alpha = 0.22f)
                                else -> Color.Transparent
                            }
                        )
                        .padding(vertical = 7.dp),
                    color = if (if (tv) focused else sel) Color.Black else Col.Text,
                    fontSize = 13.sp,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

/** − valor + compacto. */
@Composable
fun MiniStepper(value: String, keyPrefix: String, onMinus: () -> Unit, onPlus: () -> Unit, focus: androidx.compose.ui.focus.FocusRequester? = null) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(Col.Bg.copy(alpha = 0.55f)).padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepBtn("−", "$keyPrefix-minus", onMinus, focus)
        Text(value, color = Col.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 70.dp).padding(horizontal = 6.dp))
        StepBtn("+", "$keyPrefix-plus", onPlus)
    }
}

@Composable
private fun StepBtn(t: String, key: String, onClick: () -> Unit, focus: androidx.compose.ui.focus.FocusRequester? = null) {
    Focusable(key = key, shape = RoundedCornerShape(8.dp), focusScale = 1f, focusRequester = focus, onClick = onClick) { focused ->
        Text(t, Modifier.background(if (focused) Color.White else Color.White.copy(alpha = 0.1f)).padding(horizontal = 14.dp, vertical = 5.dp),
            color = if (focused) Color.Black else Col.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun StepperRow(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit, keyPrefix: String, note: String? = null) {
    SettingRow(label, note) { MiniStepper(value, keyPrefix, onMinus, onPlus) }
}

@Composable
fun ChoiceRow(label: String, options: List<String>, selected: Int, keyPrefix: String, note: String? = null, onSelect: (Int) -> Unit) {
    // Tele: lo que es sí o no se cambia pulsando la fila, y a la derecha pone cómo está
    if (LocalDims.current.tv && (options == listOf("Sí", "No") || options == listOf("Mostrar", "Ocultar"))) { TvDivider(); TvRow(label, onOff(selected == 0), note, "$keyPrefix-0") { onSelect(1 - selected) }; return }
    SettingRow(label, note) { Segmented(options, selected, keyPrefix, onSelect) }
}

/** Tipografías de subtítulos: cada opción se muestra con su propia letra. */
@Composable
fun FontPicker(selected: Int, keyPrefix: String, onSelect: (Int) -> Unit) {
    val tv = LocalDims.current.tv
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SubFontNames.forEachIndexed { i, n ->
            val sel = i == selected
            Focusable(key = "$keyPrefix-$i", shape = RoundedCornerShape(8.dp), focusScale = 1.04f, onClick = { onSelect(i) }) { f ->
                Text(
                    n,
                    Modifier.background(
                        when {
                            tv && f -> Color.White
                            tv && sel -> Color.White.copy(alpha = 0.34f)
                            sel -> Color.White
                            f -> Color.White.copy(alpha = 0.22f)
                            else -> Color.White.copy(alpha = 0.08f)
                        }
                    ).padding(horizontal = 12.dp, vertical = 7.dp),
                    color = if (if (tv) f else sel) Color.Black else Col.Text,
                    fontFamily = subFontFamily(i),
                    fontSize = 14.sp,
                    maxLines = 1,
                )
            }
        }
    }
}
