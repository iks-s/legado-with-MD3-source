package io.legado.app.domain.model.readaloud

/** Director progress only: Ready does not mean that TTS synthesis or playback succeeded. */
enum class SpeechPerformanceStage(val isRunning: Boolean = false) {
    Idle, Queued(true), Throttled(true), Requesting(true), Validating(true),
    Ready, Unchanged, Fallback, Skipped, Cancelled,
}

enum class SpeechPerformanceReason {
    None, Disabled, UnsupportedVoice, NotPermitted, UnsuitableText, NoModel,
    RequestFailed, TimedOut, InvalidResponse,
}

/** Contains no source text, scene context, provider errors or model response. */
data class SpeechPerformanceProgress(
    val stage: SpeechPerformanceStage = SpeechPerformanceStage.Idle,
    val reason: SpeechPerformanceReason = SpeechPerformanceReason.None,
    val fromCache: Boolean = false,
    val cueIndex: Int = -1,
    /** Single cached failure revision, opaque and unrelated to the source text or audio cache key. */
    val retryKey: String? = null,
)
