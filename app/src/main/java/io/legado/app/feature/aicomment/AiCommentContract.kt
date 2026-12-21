package io.legado.app.feature.aicomment

import androidx.compose.runtime.Stable
import io.legado.app.domain.model.AiCommentContextScope
import io.legado.app.domain.model.AiCommentReplyRole
import io.legado.app.domain.model.AiCommentStyle
import io.legado.app.domain.model.AiCommentTarget
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf

@Stable
data class AiCommentReplyUi(
    val id: String,
    val role: AiCommentReplyRole,
    val text: String,
    val isSimulated: Boolean = false,
    val speakerName: String? = null,
)

@Stable
data class AiCommentItemUi(
    val id: String,
    val style: AiCommentStyle,
    val text: String,
    val speakerName: String? = null,
    val localLikeCount: Int,
    val simulatedLikeCount: Int,
    val locallyLiked: Boolean,
    val replies: ImmutableList<AiCommentReplyUi>,
    val aiReplyInterrupted: Boolean,
)

@Stable
data class AiCommentModelUi(val id: String, val name: String)

@Stable
data class AiCommentUiState(
    val loading: Boolean = false,
    val autoGenerate: Boolean = false,
    val target: AiCommentTarget? = null,
    val comments: ImmutableList<AiCommentItemUi> = persistentListOf(),
    val models: ImmutableList<AiCommentModelUi> = persistentListOf(),
    val globalPrompt: String = "",
    val bookPrompt: String = "",
    val selectedModelId: String = "",
    val enabledStyles: ImmutableSet<AiCommentStyle> = persistentSetOf(),
    /** How many distinct comments one paragraph gets (1-3); each keeps random 1-3 replies. */
    val commentsPerParagraph: Int = 1,
    val humanizerEnabled: Boolean = true,
    val humanizerSkill: String = "",
    val interruptedBatch: Boolean = false,
    val chapterAvailable: Boolean = false,
    val generatedParagraphCount: Int = 0,
    val busy: Boolean = false,
    val busyReplyCommentId: String? = null,
    val error: AiCommentFailureUi? = null,
    val settingsSaved: Boolean = false,
    val retryConfirmation: AiCommentRetryConfirmation? = null,
)

enum class AiCommentFailureUi {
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

@Stable
data class AiCommentRetryConfirmation(
    val style: AiCommentStyle?,
    val replyCommentId: String? = null,
    val scope: AiCommentContextScope? = null,
)

sealed interface AiCommentIntent {
    data class AutoGenerate(val enabled: Boolean) : AiCommentIntent
    data class Load(val target: AiCommentTarget, val chapterTargets: List<AiCommentTarget> = emptyList()) : AiCommentIntent
    data class GlobalPrompt(val value: String) : AiCommentIntent
    data class BookPrompt(val value: String) : AiCommentIntent
    data class SelectModel(val id: String) : AiCommentIntent
    data class ToggleStyle(val style: AiCommentStyle, val enabled: Boolean) : AiCommentIntent
    data class CommentsPerParagraph(val count: Int) : AiCommentIntent
    data class HumanizerEnabled(val enabled: Boolean) : AiCommentIntent
    data class HumanizerSkill(val value: String) : AiCommentIntent
    data object SavePreferences : AiCommentIntent
    data class Generate(val style: AiCommentStyle? = null, val confirmedRetry: Boolean = false) : AiCommentIntent
    data class GenerateBatch(val scope: AiCommentContextScope, val style: AiCommentStyle?) : AiCommentIntent
    data class ToggleLike(val commentId: String) : AiCommentIntent
    data class SendReply(val commentId: String, val text: String) : AiCommentIntent
    data class GenerateAiReply(val commentId: String, val confirmedRetry: Boolean = false) : AiCommentIntent
    data object ConfirmRetry : AiCommentIntent
    data object DismissRetry : AiCommentIntent
    data object DismissError : AiCommentIntent
}
