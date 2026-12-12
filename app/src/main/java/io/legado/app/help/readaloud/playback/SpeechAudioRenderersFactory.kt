package io.legado.app.help.readaloud.playback

import android.content.Context
import android.os.Build
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

/** Decode speech to PCM so passthrough/offload cannot bypass automatic gain. */
@UnstableApi
internal class SpeechAudioRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    public override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean,
    ): AudioSink {
        val sink = DefaultAudioSink.Builder(context)
            // Float output skips the custom processor chain in Media3 1.11.
            .setEnableFloatOutput(false)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .setAudioProcessors(arrayOf(SpeechLoudnessAudioProcessor()))
            .build()
        return object : ForwardingAudioSink(sink) {
            override fun supportsFormat(format: Format): Boolean =
                format.sampleMimeType == MimeTypes.AUDIO_RAW && super.supportsFormat(format)

            override fun getFormatSupport(format: Format): Int =
                if (format.sampleMimeType == MimeTypes.AUDIO_RAW) super.getFormatSupport(format)
                else AudioSink.SINK_FORMAT_UNSUPPORTED

            override fun getFormatOffloadSupport(format: Format): AudioOffloadSupport =
                AudioOffloadSupport.DEFAULT_UNSUPPORTED

            override fun setOffloadMode(offloadMode: Int) {
                if (Build.VERSION.SDK_INT >= 29) {
                    super.setOffloadMode(AudioSink.OFFLOAD_MODE_DISABLED)
                }
            }
        }
    }
}
