package io.legado.app.feature.aicomment

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.domain.gateway.AiCommentGateway
import io.legado.app.domain.gateway.AiCommentOperationException
import io.legado.app.domain.model.AiCommentBatchRequest
import io.legado.app.domain.model.AiCommentContextScope
import io.legado.app.domain.model.AiCommentSnapshot
import io.legado.app.domain.model.AiCommentStyle
import io.legado.app.domain.model.AiCommentTarget
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AiCommentViewModel(private val repository: AiCommentGateway) : ViewModel() {
    private val _uiState = MutableStateFlow(AiCommentUiState())
    val uiState = _uiState.asStateFlow()
    private var activeTarget: AiCommentTarget? = null
    private var chapterTargets: List<AiCommentTarget> = emptyList()
    private var loadJob: Job? = null
    private var actionJob: Job? = null

    init {
        viewModelScope.launch { repository.autoGenerate.collect { enabled ->
            _uiState.update { it.copy(autoGenerate = enabled) }
        } }
        viewModelScope.launch { repository.chapterCommentsRevision.collect {
            val target = activeTarget ?: return@collect
            if (!_uiState.value.busy) {
                try {
                    val snapshot = repository.load(target)
                    if (activeTarget == target) _uiState.update { current -> current.copy(comments = snapshot.toUiState().comments) }
                } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
            }
        } }
    }

    fun onIntent(intent: AiCommentIntent) {
        when (intent) {
            is AiCommentIntent.AutoGenerate -> {
                viewModelScope.launch {
                    try {
                        repository.setAutoGenerate(intent.enabled)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        _uiState.update { it.copy(error = error.toFailureUi()) }
                    }
                }
            }
            is AiCommentIntent.Load -> load(intent.target, intent.chapterTargets)
            is AiCommentIntent.GlobalPrompt -> _uiState.update { it.copy(globalPrompt = intent.value, settingsSaved = false, error = null) }
            is AiCommentIntent.BookPrompt -> _uiState.update { it.copy(bookPrompt = intent.value, settingsSaved = false, error = null) }
            is AiCommentIntent.SelectModel -> _uiState.update { it.copy(selectedModelId = intent.id, settingsSaved = false) }
            is AiCommentIntent.ToggleStyle -> _uiState.update {
                val styles = (if (intent.enabled) it.enabledStyles + intent.style else it.enabledStyles - intent.style).toImmutableSet()
                it.copy(enabledStyles = styles, settingsSaved = false)
            }
            is AiCommentIntent.CommentsPerParagraph -> _uiState.update {
                it.copy(commentsPerParagraph = intent.count.coerceIn(1, 3), settingsSaved = false)
            }
            is AiCommentIntent.HumanizerEnabled -> _uiState.update { it.copy(humanizerEnabled = intent.enabled, settingsSaved = false) }
            is AiCommentIntent.HumanizerSkill -> _uiState.update { it.copy(humanizerSkill = intent.value.take(6000), settingsSaved = false) }
            AiCommentIntent.SavePreferences -> savePreferences()
            is AiCommentIntent.Generate -> generate(intent.style, intent.confirmedRetry)
            is AiCommentIntent.GenerateBatch -> generate(intent.style, confirmedRetry = false, scope = intent.scope)
            is AiCommentIntent.ToggleLike -> mutate { target -> repository.toggleLike(target, intent.commentId) }
            is AiCommentIntent.SendReply -> mutate { target -> repository.addUserReply(target, intent.commentId, intent.text) }
            is AiCommentIntent.GenerateAiReply -> generateReply(intent.commentId, intent.confirmedRetry)
            AiCommentIntent.ConfirmRetry -> {
                val retry = _uiState.value.retryConfirmation ?: return
                _uiState.update { it.copy(retryConfirmation = null) }
                if (retry.replyCommentId == null) generate(retry.style, confirmedRetry = true, scope = retry.scope)
                else generateReply(retry.replyCommentId, confirmedRetry = true)
            }
            AiCommentIntent.DismissRetry -> _uiState.update { it.copy(retryConfirmation = null) }
            AiCommentIntent.DismissError -> _uiState.update { it.copy(error = null) }
        }
    }

    private fun load(target: AiCommentTarget, targets: List<AiCommentTarget>) {
        chapterTargets = targets.filter { it.bookUrl == target.bookUrl && it.chapterIndex == target.chapterIndex }
        _uiState.update { it.copy(chapterAvailable = chapterTargets.isNotEmpty()) }
        if (activeTarget == target && (_uiState.value.loading || _uiState.value.target == target)) return
        activeTarget = target
        loadJob?.cancel()
        actionJob?.cancel()
        _uiState.value = AiCommentUiState(loading = true, target = target, chapterAvailable = chapterTargets.isNotEmpty())
        loadJob = viewModelScope.launch {
            try {
                val snapshot = repository.load(target)
                if (activeTarget == target) _uiState.value = snapshot.toUiState()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (activeTarget == target) _uiState.update { it.copy(loading = false, error = error.toFailureUi()) }
            }
        }
    }

    private fun savePreferences() {
        val target = activeTarget ?: return
        if (_uiState.value.busy) return
        val state = _uiState.value
        actionJob = viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null, settingsSaved = false) }
            try {
                val snapshot = repository.savePreferences(
                    target, state.globalPrompt, state.bookPrompt, state.selectedModelId,
                    state.enabledStyles, state.commentsPerParagraph, state.humanizerEnabled, state.humanizerSkill,
                )
                if (activeTarget == target) _uiState.value = snapshot.toUiState().copy(settingsSaved = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (activeTarget == target) _uiState.update { it.copy(busy = false, error = error.toFailureUi()) }
            }
        }
    }

    private fun generate(style: AiCommentStyle?, confirmedRetry: Boolean, scope: AiCommentContextScope? = null) {
        val target = activeTarget ?: return
        if (_uiState.value.busy) return
        actionJob = viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null, retryConfirmation = null, generatedParagraphCount = 0) }
            try {
                val current = _uiState.value
                repository.savePreferences(target, current.globalPrompt, current.bookPrompt, current.selectedModelId, current.enabledStyles, current.commentsPerParagraph, current.humanizerEnabled, current.humanizerSkill)
                if (scope == null) {
                    val snapshot = repository.generate(target, style, confirmedRetry)
                    if (activeTarget == target) _uiState.value = snapshot.toUiState()
                } else {
                    val results = repository.generateBatch(
                        AiCommentBatchRequest(chapterTargets, scope, target.paragraphOrdinal), style, confirmedRetry,
                    )
                    val snapshot = repository.load(target)
                    if (activeTarget == target) _uiState.value = snapshot.toUiState().copy(generatedParagraphCount = results.size)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (activeTarget != target) return@launch
                val failure = error.toFailureUi()
                if (failure == AiCommentFailureUi.INTERRUPTED_CONFIRMATION_REQUIRED) {
                    _uiState.update { it.copy(busy = false, retryConfirmation = AiCommentRetryConfirmation(style, scope = scope)) }
                } else _uiState.update { it.copy(busy = false, error = failure) }
            }
        }
    }

    private fun generateReply(commentId: String, confirmedRetry: Boolean) {
        val target = activeTarget ?: return
        if (_uiState.value.busy) return
        actionJob = viewModelScope.launch {
            _uiState.update { it.copy(busy = true, busyReplyCommentId = commentId, error = null, retryConfirmation = null) }
            try {
                val current = _uiState.value
                repository.savePreferences(target, current.globalPrompt, current.bookPrompt, current.selectedModelId, current.enabledStyles, current.commentsPerParagraph, current.humanizerEnabled, current.humanizerSkill)
                val snapshot = repository.generateAiReply(target, commentId, confirmedRetry)
                if (activeTarget == target) _uiState.value = snapshot.toUiState()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (activeTarget != target) return@launch
                val failure = error.toFailureUi()
                if (failure == AiCommentFailureUi.INTERRUPTED_CONFIRMATION_REQUIRED) {
                    _uiState.update { it.copy(busy = false, busyReplyCommentId = null, retryConfirmation = AiCommentRetryConfirmation(null, commentId)) }
                } else _uiState.update { it.copy(busy = false, busyReplyCommentId = null, error = failure) }
            }
        }
    }

    private fun mutate(block: suspend (AiCommentTarget) -> AiCommentSnapshot) {
        val target = activeTarget ?: return
        if (_uiState.value.busy) return
        val draft = _uiState.value
        actionJob = viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null) }
            try {
                val snapshot = block(target)
                if (activeTarget == target) _uiState.value = snapshot.toUiState().copy(
                    globalPrompt = draft.globalPrompt,
                    bookPrompt = draft.bookPrompt,
                    selectedModelId = draft.selectedModelId,
                    enabledStyles = draft.enabledStyles,
                    commentsPerParagraph = draft.commentsPerParagraph,
                    settingsSaved = draft.settingsSaved,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (activeTarget == target) _uiState.update { it.copy(busy = false, error = error.toFailureUi()) }
            }
        }
    }

    private fun AiCommentSnapshot.toUiState() = AiCommentUiState(
        target = target,
        autoGenerate = preferences.autoGenerate,
        chapterAvailable = chapterTargets.isNotEmpty(),
        comments = thread.comments.map { comment -> AiCommentItemUi(
            id = comment.id,
            style = comment.style,
            text = comment.text,
            speakerName = comment.speakerName,
            localLikeCount = comment.localLikeCount,
            simulatedLikeCount = comment.simulatedLikeCount,
            locallyLiked = comment.locallyLiked,
             replies = comment.replies.map { AiCommentReplyUi(it.id, it.role, it.text, it.isSimulated, it.speakerName) }.toImmutableList(),
            aiReplyInterrupted = comment.pendingAiReplyRequestId != null,
        ) }.toImmutableList(),
        models = models.map { AiCommentModelUi(it.id, it.displayName) }.toImmutableList(),
        globalPrompt = preferences.globalPrompt,
        bookPrompt = preferences.bookPrompt,
        selectedModelId = preferences.selectedModelId,
        enabledStyles = preferences.enabledStyles.toImmutableSet(),
        commentsPerParagraph = preferences.commentsPerParagraph,
        humanizerEnabled = preferences.humanizerEnabled,
        humanizerSkill = preferences.humanizerSkill,
        interruptedBatch = thread.pendingRequestKind == io.legado.app.domain.model.AiCommentRequestKind.COMMENT_BATCH && thread.pendingRequestId != null,
    )

    private fun Exception.toFailureUi(): AiCommentFailureUi = (this as? AiCommentOperationException)?.failure
        ?.let { failure -> runCatching { AiCommentFailureUi.valueOf(failure.name) }.getOrNull() }
        ?: AiCommentFailureUi.REQUEST
}
