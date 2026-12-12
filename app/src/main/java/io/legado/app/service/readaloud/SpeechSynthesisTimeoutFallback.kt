package io.legado.app.service.readaloud

import io.legado.app.domain.model.readaloud.ReadAloudVoice
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/** A synthesis deadline, distinct from cancellation of the playback/download job. */
internal class SpeechSynthesisTimeoutException(message: String) : IOException(message)

internal const val SPEECH_SYNTHESIS_ATTEMPT_TIMEOUT_MS = 45_000L

/** Keep the assigned voice first; only a timeout permits one temporary replacement. */
internal suspend fun <T> synthesizeWithVoiceTimeoutFallback(
    primary: ReadAloudVoice,
    fallback: suspend () -> ReadAloudVoice?,
    timeoutMillis: Long = SPEECH_SYNTHESIS_ATTEMPT_TIMEOUT_MS,
    synthesize: suspend (ReadAloudVoice) -> T,
): T {
    // Wrap the value so a legitimate null/false result is not mistaken for a deadline.
    data class Completed<T>(val value: T)
    suspend fun attempt(voice: ReadAloudVoice): T {
        val completed = withTimeoutOrNull(timeoutMillis) { Completed(synthesize(voice)) }
        if (completed == null) {
            currentCoroutineContext().ensureActive()
            throw SpeechSynthesisTimeoutException("音色合成等待超时")
        }
        return completed.value
    }

    return try {
        attempt(primary)
    } catch (error: IOException) {
        currentCoroutineContext().ensureActive()
        if (error !is SocketTimeoutException && error !is SpeechSynthesisTimeoutException) throw error
        val replacement = fallback()?.takeUnless { it.id == primary.id } ?: throw error
        currentCoroutineContext().ensureActive()
        // No recursion: a second timeout or any other failure escapes to the caller.
        attempt(replacement)
    }
}

/** Membership alone is insufficient: pool/voice switches and executable engines still apply. */
internal fun samePoolTimeoutVoices(
    primary: ReadAloudVoice,
    poolByVoice: Map<String, Set<String>>,
    enabledVoices: List<ReadAloudVoice>,
    isExecutable: (ReadAloudVoice) -> Boolean,
): List<ReadAloudVoice> {
    val pools = poolByVoice[primary.id].orEmpty()
    if (pools.isEmpty()) return emptyList()
    return enabledVoices.filter { voice ->
        voice.id != primary.id && voice.enabled && voice.available && !voice.excluded &&
            poolByVoice[voice.id].orEmpty().any { it in pools } && isExecutable(voice)
    }.distinctBy(ReadAloudVoice::id)
}
