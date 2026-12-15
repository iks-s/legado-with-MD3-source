package io.legado.app.domain.usecase

import io.legado.app.domain.gateway.AiProfileGateway
import io.legado.app.domain.gateway.AiTextGateway
import io.legado.app.domain.gateway.CloudTtsEngineGateway
import io.legado.app.domain.model.AiGenerateRequest
import io.legado.app.domain.model.AiMessage
import io.legado.app.domain.model.AiMessageRole
import io.legado.app.domain.model.AiReasoningLevel
import io.legado.app.domain.model.AiTaskType
import io.legado.app.domain.model.readaloud.CloudTtsProviderType
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.domain.model.readaloud.SpeechPerformance
import io.legado.app.domain.model.readaloud.SpeechPerformanceProgress
import io.legado.app.domain.model.readaloud.SpeechPerformanceReason
import io.legado.app.domain.model.readaloud.SpeechPerformanceStage
import io.legado.app.domain.model.readaloud.SpeechSynthesisInput
import io.legado.app.domain.model.settings.ReadAloudSettings
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One serial, rate-limited director shared by live playback, prefetch and audio downloads. */
class PrepareSpeechPerformanceUseCase(
    private val profiles: AiProfileGateway,
    private val textGateway: AiTextGateway,
    private val cloudEngines: CloudTtsEngineGateway,
) {
    private data class CachedResult(val input: SpeechSynthesisInput, val progress: SpeechPerformanceProgress)

    private val mutex = Mutex()
    private val cache = LinkedHashMap<String, CachedResult>()
    private var nextRequestAt = 0L

    suspend operator fun invoke(
        original: String,
        voice: ReadAloudVoice,
        settings: ReadAloudSettings,
        context: String = "",
        retryKey: String? = null,
        isCurrent: suspend () -> Boolean = { true },
        onProgress: suspend (SpeechPerformanceProgress) -> Unit = {},
    ): SpeechSynthesisInput {
        val plain = SpeechSynthesisInput(original)
        // Permission is checked against the FINAL voice, including any runtime fallback route.
        val skipReason = when {
            !settings.speechPerformanceEnabled -> SpeechPerformanceReason.Disabled
            voice.engineType != ReadAloudVoice.ENGINE_HTTP && voice.engineType != ReadAloudVoice.ENGINE_CLOUD -> SpeechPerformanceReason.UnsupportedVoice
            voice.engineType == ReadAloudVoice.ENGINE_HTTP && voice.engineId !in settings.speechPerformanceHttpEngineIds -> SpeechPerformanceReason.NotPermitted
            voice.engineType == ReadAloudVoice.ENGINE_CLOUD && voice.engineId !in settings.speechPerformanceCloudEngineIds -> SpeechPerformanceReason.NotPermitted
            voice.engineType == ReadAloudVoice.ENGINE_CLOUD && !cloudProviderSupportsPerformance(voice) -> SpeechPerformanceReason.UnsupportedVoice
            !SpeechPerformance.canAnnotate(original) -> SpeechPerformanceReason.UnsuitableText
            else -> null
        }
        if (skipReason != null) {
            if (retryKey == null) onProgress(SpeechPerformanceProgress(SpeechPerformanceStage.Skipped, skipReason))
            return plain
        }
        var retryFailure: SpeechPerformanceProgress? = null
        try {
            if (retryKey == null) onProgress(SpeechPerformanceProgress(SpeechPerformanceStage.Queued))
            return mutex.withLock {
                val preset = profiles.getTaskPreset(AiTaskType.ANALYZE_SPEECH)
                    ?: profiles.getTaskPreset(AiTaskType.CHAT)
                if (preset == null) {
                    if (retryKey == null) onProgress(SpeechPerformanceProgress(SpeechPerformanceStage.Skipped, SpeechPerformanceReason.NoModel))
                    return@withLock plain
                }
                val prompt = settings.speechPerformancePrompt.ifBlank { SpeechPerformance.defaultPrompt } +
                    "\n\n" + SpeechPerformance.HARD_CONSTRAINTS
                val model = preset.model
                val params = preset.params.copy(temperature = 0f, reasoningLevel = AiReasoningLevel.OFF)
                val identity = hash(listOf(
                    SpeechPerformance.VERSION, model.id, model.modelId, model.provider.id,
                    model.provider.protocol, model.provider.baseUrl, model.provider.chatPath,
                    model.provider.responsesPath, model.provider.messagesPath, params.toString(),
                    model.defaultParams.toString(), prompt, context, original,
                ).joinToString("\u0000"))
                val cached = cache[identity]
                if (retryKey != null) {
                    // Validate the exact input AND failure revision while holding the same serial lock.
                    // A queued duplicate must never evict a newer failure or a successful result.
                    if (cached?.progress?.stage != SpeechPerformanceStage.Fallback ||
                        cached.progress.retryKey != retryKey || !isCurrent()
                    ) return@withLock cached?.input ?: plain
                    retryFailure = cached.progress
                    onProgress(SpeechPerformanceProgress(SpeechPerformanceStage.Queued))
                } else if (cached != null) {
                    onProgress(cached.progress.copy(fromCache = true))
                    return@withLock cached.input
                }
                val waitMillis = (nextRequestAt - System.currentTimeMillis()).coerceAtLeast(0L)
                if (waitMillis > 0) {
                    onProgress(SpeechPerformanceProgress(SpeechPerformanceStage.Throttled))
                    delay(waitMillis)
                }
                if (retryKey != null) {
                    // Playback may have moved during throttling. Leave its failure cached in that case.
                    if (!isCurrent()) {
                        onProgress(requireNotNull(cached).progress)
                        return@withLock cached.input
                    }
                    // Keep the old failure until this serialized attempt commits a replacement.
                    // Cancellation must leave the same key usable without creating a new failure.
                }
                onProgress(SpeechPerformanceProgress(SpeechPerformanceStage.Requesting))
                var failure = SpeechPerformanceReason.TimedOut
                val performed = try {
                    withTimeoutOrNull(20_000L) {
                        textGateway.generate(AiGenerateRequest(
                            model = model,
                            params = params,
                            messages = listOf(
                                AiMessage(AiMessageRole.SYSTEM, prompt),
                                AiMessage(AiMessageRole.USER, "场景参考（不是台词）：\n$context"),
                                AiMessage(AiMessageRole.USER, original),
                            ),
                            timeoutMillis = 20_000L,
                        )).getOrThrow().text
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failure = SpeechPerformanceReason.RequestFailed
                    null
                } finally {
                    // Pace completed/failed requests too; failures must not turn prefetch into a burst.
                    nextRequestAt = System.currentTimeMillis() + 1_000L
                }
                if (performed != null) onProgress(SpeechPerformanceProgress(SpeechPerformanceStage.Validating))
                val valid = performed != null && SpeechPerformance.isValid(original, performed)
                val progress = when {
                    performed == null -> SpeechPerformanceProgress(SpeechPerformanceStage.Fallback, failure)
                    !valid -> SpeechPerformanceProgress(SpeechPerformanceStage.Fallback, SpeechPerformanceReason.InvalidResponse)
                    performed == original -> SpeechPerformanceProgress(SpeechPerformanceStage.Unchanged)
                    else -> SpeechPerformanceProgress(SpeechPerformanceStage.Ready)
                }
                val result = if (valid) {
                    val (synthesisText, instruction) = if (voice.engineType == ReadAloudVoice.ENGINE_CLOUD) {
                        SpeechPerformance.cloudInput(original, performed!!)
                    } else performed!! to ""
                    SpeechSynthesisInput(synthesisText, "${SpeechPerformance.VERSION}:$identity:${hash(performed)}", instruction)
                } else plain
                val cachedProgress = if (progress.stage == SpeechPerformanceStage.Fallback) {
                    progress.copy(retryKey = java.util.UUID.randomUUID().toString())
                } else progress
                cache[identity] = CachedResult(result, cachedProgress)
                while (cache.size > 512) cache.remove(cache.keys.first())
                onProgress(cachedProgress)
                result
            }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                onProgress(retryFailure ?: SpeechPerformanceProgress(SpeechPerformanceStage.Cancelled))
            }
            throw cancelled
        } catch (_: Exception) {
            // No use-case retry or raw request/response logging. Provider retries may still apply.
            onProgress(SpeechPerformanceProgress(SpeechPerformanceStage.Fallback, SpeechPerformanceReason.RequestFailed))
            return plain
        }
    }

    private suspend fun cloudProviderSupportsPerformance(voice: ReadAloudVoice): Boolean {
        val engine = cloudEngines.get(voice.engineId) ?: return false
        return engine.enabled && engine.provider.supportsSpeechPerformanceInstructions(engine.model)
    }

    private fun hash(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}
