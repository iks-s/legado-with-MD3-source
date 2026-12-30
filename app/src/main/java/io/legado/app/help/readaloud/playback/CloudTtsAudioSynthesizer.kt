package io.legado.app.help.readaloud.playback

import io.legado.app.domain.gateway.CloudTtsEngineGateway
import io.legado.app.domain.model.readaloud.CloudTtsEngine
import io.legado.app.domain.model.readaloud.CloudTtsProviderType
import io.legado.app.domain.model.readaloud.MimoTtsModelIds
import io.legado.app.domain.model.readaloud.CloudTtsSynthesisRequest
import io.legado.app.domain.model.readaloud.CloudTtsVoiceConfig
import io.legado.app.domain.model.readaloud.CloudTtsVoiceDescriptor
import io.legado.app.domain.model.readaloud.CharacterPerformanceProfile
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.domain.model.readaloud.SpeechRoleType
import io.legado.app.utils.GSON
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CloudTtsAudioSynthesizer(
    private val engineGateway: CloudTtsEngineGateway,
    private val mimoVoiceSampleStore: MimoVoiceSampleStore,
) {
    private val registry = CloudTtsProviderRegistry()

    suspend fun fetchVoices(engineId: String): List<CloudTtsVoiceDescriptor> =
        withContext(Dispatchers.IO) {
            val engine = engineGateway.get(engineId) ?: error("云 TTS 引擎不存在")
            require(engine.enabled) { "云 TTS 引擎已停用" }
            registry.get(engine.provider).fetchVoices(engine)
        }

    suspend fun fetchVoices(engine: CloudTtsEngine): List<CloudTtsVoiceDescriptor> =
        withContext(Dispatchers.IO) {
            registry.get(engine.provider).fetchVoices(engine)
        }

    suspend fun searchVoices(
        engine: CloudTtsEngine,
        query: String,
    ): List<CloudTtsVoiceDescriptor> =
        withContext(Dispatchers.IO) {
            registry.get(engine.provider).searchVoices(engine, query)
        }

    internal suspend fun resolveCustomVoices(
        engine: CloudTtsEngine,
        entries: List<BreezeCustomVoiceEntry>,
    ): List<CloudTtsVoiceDescriptor> =
        withContext(Dispatchers.IO) {
            registry.get(engine.provider).resolveCustomVoices(engine, entries)
        }

    suspend fun synthesize(
        engine: CloudTtsEngine,
        request: CloudTtsSynthesisRequest,
        output: File,
    ): Boolean = withContext(Dispatchers.IO) {
        val resolvedRequest = if (engine.provider == CloudTtsProviderType.Mimo &&
            MimoTtsModelIds.isVoiceClone(engine.model) && request.voiceSampleData == null && request.voiceSampleRef.isNotBlank()
        ) {
            val sample = mimoVoiceSampleStore.read(request.voiceSampleRef)
                ?: error("MiMo 克隆参考音频文件不存在，请重新选择样本")
            request.copy(
                voiceSampleData = sample,
                voiceSampleMimeType = request.voiceSampleMimeType.ifBlank {
                    if (request.voiceSampleRef.endsWith(".mp3", true)) "audio/mpeg" else "audio/wav"
                },
            )
        } else request
        val audio = registry.get(engine.provider).synthesize(engine, resolvedRequest)
        output.parentFile?.mkdirs()
        output.writeBytes(audio.bytes)
        output.length() > 0
    }

    suspend fun synthesize(
        voice: ReadAloudVoice,
        text: String,
        output: File,
        styleOverride: String = "",
        characterPerformance: CharacterPerformanceProfile? = null,
        roleType: SpeechRoleType = SpeechRoleType.Unknown,
        performanceInstruction: String = "",
    ): Boolean = withContext(Dispatchers.IO) {
        val engine = engineGateway.get(voice.engineId) ?: return@withContext false
        if (!engine.enabled) return@withContext false
        val config = runCatching {
            GSON.fromJson(voice.traitsJson, CloudTtsVoiceConfig::class.java)
        }.getOrNull() ?: CloudTtsVoiceConfig()
        val isMimoDesign = engine.provider == CloudTtsProviderType.Mimo && MimoTtsModelIds.isVoiceDesign(engine.model)
        val supportedStyles = runCatching {
            GSON.fromJson(voice.emotionCatalogJson, Array<String>::class.java).toSet()
        }.getOrDefault(emptySet())
        val emotionControl = if (config.automaticEmotion != false) {
            CloudTtsEmotionMapper.map(engine.provider, styleOverride)
        } else {
            CloudTtsEmotionControl()
        }
        val mappedStyle = emotionControl.style.takeIf { !isMimoDesign && it in supportedStyles }
        val characterInstruction = if (config.characterPersonality != false) {
            CharacterPerformanceInstructionBuilder.build(engine.provider, characterPerformance)
        } else ""
        val voiceDescription = config.voiceDescription.ifBlank {
            if (isMimoDesign) CharacterPerformanceInstructionBuilder.buildMimoVoiceIdentity(characterPerformance) else ""
        }
        val roleInstruction = if (config.thoughtPerformance != false) {
            CloudTtsRoleInstructionMapper.map(engine.provider, roleType)
        } else ""
        val instructions = listOfNotNull(
            config.instructions.takeIf(String::isNotBlank),
            emotionControl.style.takeIf { isMimoDesign && it.isNotBlank() }?.let { "本段情绪与语气：$it" },
            characterInstruction.takeIf(String::isNotBlank),
            roleInstruction.takeIf(String::isNotBlank),
            emotionControl.instruction.takeIf(String::isNotBlank),
            performanceInstruction.takeIf(String::isNotBlank)?.let { "Speech performance: $it" },
        ).joinToString(" ")
        var synthesisRequest = CloudTtsSynthesisRequest(
            text = text,
            voiceId = voice.speakerId,
            locale = config.locale,
            style = if (isMimoDesign) config.style.ifBlank { emotionControl.style } else mappedStyle ?: config.style,
            role = config.role,
            instructions = instructions,
            voiceDescription = voiceDescription,
            voiceSampleRef = config.voiceSampleRef,
            voiceSampleMimeType = config.voiceSampleMimeType,
            speed = config.speed,
            pitch = config.pitch,
            volume = config.volume,
            format = config.format,
            sampleRate = config.sampleRate,
        )
        if (engine.provider == CloudTtsProviderType.Mimo &&
            MimoTtsModelIds.isVoiceClone(engine.model) && synthesisRequest.voiceSampleRef.isNotBlank()
        ) {
            synthesisRequest = synthesisRequest.copy(
                voiceSampleData = mimoVoiceSampleStore.read(synthesisRequest.voiceSampleRef)
                    ?: error("MiMo 克隆参考音频文件不存在，请重新选择样本"),
            )
        }
        val audio = registry.get(engine.provider).synthesize(
            engine = engine,
            request = synthesisRequest,
        )
        output.parentFile?.mkdirs()
        output.writeBytes(audio.bytes)
        output.length() > 0
    }
}
