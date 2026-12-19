package io.legado.app.domain.gateway

import io.legado.app.domain.model.AiCommentFailure
import io.legado.app.domain.model.AiCommentBatchRequest
import io.legado.app.domain.model.AiCommentSnapshot
import io.legado.app.domain.model.AiCommentStyle
import io.legado.app.domain.model.AiCommentTarget
import io.legado.app.domain.model.AiCommentCharacterProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

interface AiCommentGateway {
    val autoGenerate: Flow<Boolean>
        get() = kotlinx.coroutines.flow.flowOf(false)

    suspend fun setAutoGenerate(enabled: Boolean) = Unit

    /** Monotonic local-storage revision; hosts may refresh on resume when this emits. */
    val chapterCommentsRevision: Flow<Long>
        get() = emptyFlow()

    suspend fun chapterCommentCounts(targets: List<AiCommentTarget>): Map<Int, Int>

    /** Chapters with saved paragraph comments, refreshed after local comment changes. */
    fun observeCommentedChapters(bookUrl: String): Flow<Set<Int>> = emptyFlow()

    suspend fun generateBatch(
        request: AiCommentBatchRequest,
        style: AiCommentStyle? = null,
        allowInterruptedRetry: Boolean = false,
    ): List<AiCommentSnapshot>

    suspend fun load(target: AiCommentTarget): AiCommentSnapshot

    suspend fun savePreferences(
        target: AiCommentTarget,
        globalPrompt: String,
        bookPrompt: String,
        selectedModelId: String,
        enabledStyles: Set<AiCommentStyle>,
        commentsPerParagraph: Int = 1,
        humanizerEnabled: Boolean = true,
        humanizerSkill: String = "",
    ): AiCommentSnapshot

    /** `allowInterruptedRetry` is an explicit user confirmation for a possibly billed request. */
    suspend fun generate(
        target: AiCommentTarget,
        style: AiCommentStyle?,
        allowInterruptedRetry: Boolean = false,
    ): AiCommentSnapshot

    suspend fun toggleLike(target: AiCommentTarget, commentId: String): AiCommentSnapshot

    suspend fun addUserReply(target: AiCommentTarget, commentId: String, text: String): AiCommentSnapshot

    suspend fun generateAiReply(
        target: AiCommentTarget,
        commentId: String,
        allowInterruptedRetry: Boolean = false,
    ): AiCommentSnapshot
}

/** Read-only projection of the saved image-character archive for character-voice comments. */
interface AiCommentCharacterProfileGateway {
    suspend fun profilesForComment(bookUrl: String, chapterIndex: Int, paragraphOffset: Int): List<AiCommentCharacterProfile>
}

class AiCommentOperationException(val failure: AiCommentFailure) : IllegalStateException(failure.name)
