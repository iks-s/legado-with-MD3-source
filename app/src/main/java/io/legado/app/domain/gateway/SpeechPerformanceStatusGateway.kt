package io.legado.app.domain.gateway

import io.legado.app.domain.model.readaloud.SpeechPerformanceProgress
import kotlinx.coroutines.flow.StateFlow

/** Playback owns the session token; prefetch and offline downloads never publish here. */
interface SpeechPerformanceStatusGateway {
    val progress: StateFlow<SpeechPerformanceProgress>
    fun beginSession(): Long
    fun publish(session: Long, progress: SpeechPerformanceProgress)
    fun endSession(session: Long)
    fun registerRetry(session: Long, handler: suspend (String) -> Unit)
    suspend fun retry(key: String)
}
