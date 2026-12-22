package io.legado.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class AiCommentStyle(val storageLabel: String) {
    BANTER("吐槽"),
    EXPLAIN("科普"),
    MEME("玩梗"),
    CHARACTER("人物评论"),
}

@Serializable
enum class AiCommentReplyRole {
    USER,
    AI,
}

@Serializable
data class AiCommentTarget(
    val bookUrl: String,
    val bookName: String,
    val chapterIndex: Int,
    val paragraphIndex: Int? = null,
    val characterOffset: Int? = null,
    val paragraphText: String,
    /** Stable ordinal within the chapter; kept separate from legacy character offsets. */
    val paragraphOrdinal: Int? = paragraphIndex,
)

@Serializable
enum class AiCommentContextScope {
    HALF_CHAPTER,
    FULL_CHAPTER,
}

@Serializable
data class AiCommentBatchRequest(
    /** Complete chapter in ordinal order. The scope selects the context sent to the model. */
    val targets: List<AiCommentTarget>,
    val scope: AiCommentContextScope = AiCommentContextScope.FULL_CHAPTER,
    /** Selects the current half and prioritizes this paragraph as a comment target. */
    val focusOrdinal: Int? = null,
    /** Automatic requests are persisted once per content half, including failed attempts. */
    val automatic: Boolean = false,
)

@Serializable
data class AiCommentReply(
    val id: String,
    val role: AiCommentReplyRole,
    val text: String,
    val createdAt: Long,
    /** Generated with the initial batch, not a response to a local reader message. */
    val isSimulated: Boolean = false,
    val speakerName: String? = null,
)

@Serializable
data class AiParagraphComment(
    val id: String,
    val batchId: String,
    val style: AiCommentStyle,
    val text: String,
    val createdAt: Long,
    /** Counts only this install's local likes; there is no server popularity. */
    val localLikeCount: Int = 0,
    val locallyLiked: Boolean = false,
    val replies: List<AiCommentReply> = emptyList(),
    val pendingAiReplyRequestId: String? = null,
    /** AI-simulated audience; kept separate from this install's optional like. */
    val simulatedLikeCount: Int = 0,
    /** Narrator or the exact character voice selected for this comment. */
    val speakerName: String? = null,
)

@Serializable
data class AiCommentCharacterProfile(
    val name: String,
    val aliases: List<String> = emptyList(),
    val role: String = "",
    val personality: String = "",
    val stableAppearance: String = "",
    val animeReference: String = "",
    val currentState: String = "",
)

@Serializable
enum class AiCommentRequestKind {
    COMMENT_BATCH,
    AI_REPLY,
}

@Serializable
data class AiCommentThread(
    val discussionKey: String,
    val bookUrl: String,
    val bookName: String,
    val chapterIndex: Int,
    val paragraphIndex: Int?,
    val characterOffset: Int?,
    val anchorHash: String,
    val comments: List<AiParagraphComment> = emptyList(),
    /** A persisted in-flight marker turns an interrupted request into an explicit confirm-to-retry. */
    val pendingRequestId: String? = null,
    val pendingRequestKind: AiCommentRequestKind? = null,
    val pendingReplyCommentId: String? = null,
    val updatedAt: Long = 0L,
)

/** Text-only preferences are local. Global and per-book prompts are combined, not overridden. */
@Serializable
data class AiCommentPreferences(
    val globalPrompt: String = "",
    val bookPrompt: String = "",
    val selectedModelId: String = "",
    val enabledStyles: Set<AiCommentStyle> = setOf(AiCommentStyle.CHARACTER),
    val autoGenerate: Boolean = false,
    /** How many different short comments one paragraph gets; replies below each stay random 1-3. */
    val commentsPerParagraph: Int = 1,
    val humanizerEnabled: Boolean = true,
    val humanizerSkill: String = "",
)

data class AiCommentModelOption(
    val id: String,
    val displayName: String,
)

data class AiCommentSnapshot(
    val target: AiCommentTarget,
    val thread: AiCommentThread,
    val preferences: AiCommentPreferences,
    val models: List<AiCommentModelOption>,
    val interruptedAiReplyCommentIds: Set<String> = emptySet(),
)

enum class AiCommentFailure {
    MODEL_UNAVAILABLE,
    NO_STYLE_ENABLED,
    INTERRUPTED_CONFIRMATION_REQUIRED,
    INVALID_RESPONSE,
    DUPLICATE_RESPONSE,
    COMMENT_NOT_FOUND,
    EMPTY_REPLY,
    AUTHENTICATION,
    PERMISSION,
    QUOTA,
    RATE_LIMIT,
    NETWORK,
    STORAGE,
    REQUEST,
}

/** Bounds input before it can reach a provider or file-backed discussion key. */
object AiCommentLimits {
    const val MAX_PARAGRAPH_CODE_POINTS = 2_000
    const val MAX_COMMENT_CODE_POINTS = 120
    const val MAX_REPLY_CODE_POINTS = 500
    const val MAX_PROMPT_CODE_POINTS = 2_000
    const val MAX_BATCH_SIZE = 3
    const val MAX_COMMENTS_PER_PARAGRAPH = 3
    const val MIN_COMMENTS_PER_PARAGRAPH = 1
    const val MAX_BATCH_PARAGRAPHS = 120
    const val MAX_BATCH_CONTEXT_CODE_POINTS = 18_000
    const val MAX_SIMULATED_LIKES = 999
    const val MAX_SIMULATED_REPLIES = 3
    const val MAX_SIMULATED_REPLY_CODE_POINTS = 80

    fun bounded(value: String, maxCodePoints: Int): String {
        val clean = value.replace('\u0000', ' ').trim()
        val count = clean.codePointCount(0, clean.length)
        return if (count <= maxCodePoints) clean else clean.substring(0, clean.offsetByCodePoints(0, maxCodePoints))
    }

    fun combinedPrompt(globalPrompt: String, bookPrompt: String): String = listOf(
        bounded(globalPrompt, MAX_PROMPT_CODE_POINTS),
        bounded(bookPrompt, MAX_PROMPT_CODE_POINTS),
    ).filter(String::isNotBlank).joinToString("\n\n")
}
