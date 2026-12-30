package io.legado.app.help.readaloud.cast

import android.content.Context
import io.legado.app.R
import io.legado.app.data.repository.HttpTtsRepository
import io.legado.app.help.readaloud.playback.HttpTtsAudioSynthesizer
import io.legado.app.domain.gateway.CloudTtsEngineGateway
import io.legado.app.domain.gateway.ReadAloudSettingsGateway
import io.legado.app.domain.gateway.ReadAloudVoiceGateway
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.domain.model.readaloud.SystemTtsVoiceConfig
import io.legado.app.help.readaloud.playback.CloudTtsAudioSynthesizer
import io.legado.app.help.readaloud.playback.MimoVoiceSampleStore
import io.legado.app.help.readaloud.playback.SystemTtsFileSynthesizer
import io.legado.app.ui.config.readConfig.ReadConfig
import io.legado.app.utils.GSON
import org.koin.core.context.GlobalContext
import java.io.File
import java.security.MessageDigest
import android.media.MediaMetadataRetriever
import android.content.SharedPreferences
import splitties.init.appCtx

/**
 * 音色试听：按这条音色自己的参数合成一句话，返回可直接播放的文件。
 *
 * 合成链路与朗读服务一致（云 TTS 用 [CloudTtsAudioSynthesizer] 的音色重载，系统 TTS 用
 * [SystemTtsFileSynthesizer] 文件合成），只是输出到缓存的试听目录，不进朗读队列、
 * 不影响正在播放的内容。HTTP 与朗读服务共用源脚本与并发配额。
 */
object VoiceAudition {

    private val calibrationPrefs: SharedPreferences by lazy {
        appCtx.getSharedPreferences("read_aloud_voice_loudness", Context.MODE_PRIVATE)
    }

    suspend fun synthesize(context: Context, voiceId: String, text: String): File? {
        if (voiceId.isBlank() || text.isBlank()) return null
        val koin = GlobalContext.get()
        val voice = koin.get<ReadAloudVoiceGateway>().getVoice(voiceId) ?: return null
        val cacheKey = MessageDigest.getInstance("SHA-256")
            .digest("${voice.id}:${voice.updatedAt}:$text".toByteArray())
            .joinToString("") { "%02x".format(it) }
        val output = File(File(context.cacheDir, "voice_audition"), "$cacheKey.audio")
        if (output.isFile && output.length() > 0L) return output
        val success = when (voice.engineType) {
            ReadAloudVoice.ENGINE_CLOUD ->
                CloudTtsAudioSynthesizer(
                    koin.get<CloudTtsEngineGateway>(),
                    koin.get<MimoVoiceSampleStore>(),
                )
                    .synthesize(voice, text, output)

            ReadAloudVoice.ENGINE_SYSTEM -> {
                val config = runCatching {
                    GSON.fromJson(voice.traitsJson, SystemTtsVoiceConfig::class.java)
                }.getOrNull() ?: SystemTtsVoiceConfig()
                SystemTtsFileSynthesizer(context).synthesize(
                    engine = voice.engineId,
                    voiceName = voice.speakerId,
                    text = text,
                    output = output,
                    speechRate = config.speechRate ?: globalSpeechRate(),
                    pitch = config.pitch ?: 1f,
                )
            }

            ReadAloudVoice.ENGINE_HTTP ->
                HttpTtsAudioSynthesizer(koin.get<HttpTtsRepository>()).synthesize(voice, text, output)

            else -> false
        }
        return output.takeIf { success && it.length() > 0 }?.also { updateCalibration(voice.id, it) }
    }

    suspend fun ensureCached(context: Context, voiceId: String): File? =
        synthesize(context, voiceId, defaultPreviewText(context))

    fun gainMb(voiceId: String): Int = calibrationPrefs.getInt("gain:$voiceId", 0).coerceIn(-1800, 1800)

    private fun updateCalibration(voiceId: String, file: File) {
        val durationMs = runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally {
                retriever.release()
            }
        }.getOrDefault(0L)
        if (durationMs <= 0L) return
        // A provider-independent loudness proxy: encoded bytes per second is stable enough to
        // detect very quiet/very loud cached samples, while the gain is deliberately bounded.
        val bytesPerSecond = file.length().toDouble() / (durationMs / 1000.0).coerceAtLeast(0.5)
        val gain = ((18.0 - 20.0 * kotlin.math.log10(bytesPerSecond.coerceAtLeast(1.0) / 12_000.0)) * 100.0)
            .toInt().coerceIn(-1800, 1800)
        calibrationPrefs.edit().putInt("gain:$voiceId", gain).putLong("sample:$voiceId", System.currentTimeMillis()).apply()
    }

    /** 与 TTSReadAloudService.applyPreset 同源的全局语速，音色自身没配语速时用它。 */
    private fun globalSpeechRate(): Float = when {
        ReadConfig.ttsFollowSys -> 1f
        else -> (ReadConfig.ttsSpeechRate + 5) / 10f
    }

    /** 通用试听文本：用户在角色声音池里自定义过就用他的，否则用内置示例句。 */
    fun defaultPreviewText(context: Context): String =
        GlobalContext.get().get<ReadAloudSettingsGateway>().currentSettings.voicePreviewText
            ?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.cloud_tts_voice_preview_text)
}
