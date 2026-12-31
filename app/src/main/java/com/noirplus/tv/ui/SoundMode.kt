package com.noirplus.tv.ui

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.noirplus.tv.data.SoundShape
import java.nio.ByteBuffer

/** Cómo suena lo que ves: normal, con las voces más claras o en modo noche (los golpes, más bajos). */
object SoundMode {
    /** Lo lee el hilo del sonido: cambia al momento, sin cortes. */
    @Volatile var mode = SoundShape.NORMAL
    val names = listOf("Normal", "Voces claras", "Modo noche")
}

/** Va detrás del descodificador. Con el sonido enviado tal cual a la barra (Dolby directo) no interviene. */
@OptIn(UnstableApi::class)
class VoiceProcessor : BaseAudioProcessor() {
    private var shape: SoundShape? = null
    private var buf = ShortArray(0)
    private var told = -1

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT && inputAudioFormat.channelCount in 1..8) inputAudioFormat else AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val m = SoundMode.mode
        val s = shape
        if (m != told) { told = m; android.util.Log.d("NoirSonido", "modo $m, ${inputAudioFormat.channelCount} canales") }
        if (m == SoundShape.NORMAL || s == null) out.put(inputBuffer)
        else {
            val n = size / 2
            if (buf.size < n) buf = ShortArray(n)
            inputBuffer.asShortBuffer().get(buf, 0, n)
            inputBuffer.position(inputBuffer.limit())
            s.process(buf, n / inputAudioFormat.channelCount, m)
            out.asShortBuffer().put(buf, 0, n)
            out.position(size)
        }
        out.flip()
    }

    override fun onFlush() { shape = SoundShape(inputAudioFormat.sampleRate, inputAudioFormat.channelCount) }
    override fun onReset() { shape = null; buf = ShortArray(0) }
}
