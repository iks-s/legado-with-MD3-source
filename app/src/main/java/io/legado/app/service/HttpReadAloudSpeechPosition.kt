package io.legado.app.service

import io.legado.app.feature.reader.core.cast.CastMarkers

/** The exact director input and final route used by a media item. */
internal data class HttpReadAloudPerformanceTarget(
    val text: String,
    val voice: io.legado.app.domain.model.readaloud.ReadAloudVoice,
    val wholeParagraph: Boolean,
)

/** Main-thread activation shared by the remaining/full variants of one prepared input. */
internal class HttpReadAloudMediaOwner(private val isCurrent: () -> Boolean) {
    private var activated = false

    fun activate(): Boolean {
        if (activated || !isCurrent()) return false
        activated = true
        return true
    }
}

/** 裁音、句中合成和进度回报共用同一份发声文本与正文坐标映射。 */
internal class HttpReadAloudSpeechPosition(
    val spoken: CastMarkers.Spoken,
    private val storedStart: Int,
    val performanceProgress: io.legado.app.domain.model.readaloud.SpeechPerformanceProgress? = null,
    val performanceTarget: HttpReadAloudPerformanceTarget? = null,
    val mediaOwner: HttpReadAloudMediaOwner? = null,
) {
    fun withPerformanceProgress(
        progress: io.legado.app.domain.model.readaloud.SpeechPerformanceProgress?,
        target: HttpReadAloudPerformanceTarget? = performanceTarget,
    ) = HttpReadAloudSpeechPosition(spoken, storedStart, progress, target, mediaOwner)

    private val start = spoken.spokenOf(storedStart)
    val remainingText: String get() = spoken.text.substring(start)
    val startFraction: Double get() = start.toDouble() / spoken.text.length.coerceAtLeast(1)

    fun storedOffset(positionMs: Long, durationMs: Long): Int {
        var spokenOffset = httpReadAloudParagraphOffset(
            spoken.text.length, start, positionMs, durationMs,
        ).coerceAtMost((spoken.text.length - 1).coerceAtLeast(start))
        if (spokenOffset in 1 until spoken.text.length &&
            spoken.text[spokenOffset].isLowSurrogate() && spoken.text[spokenOffset - 1].isHighSurrogate()
        ) spokenOffset--
        return spoken.storedOf(spokenOffset)
    }
}
