package io.legado.app.service.readaloud

import io.legado.app.constant.AppLog
import io.legado.app.constant.EventBus
import io.legado.app.utils.postEvent
import io.legado.app.help.readaloud.cast.AiCastAssignUseCase
import io.legado.app.help.readaloud.cast.AiCastAutoScheduler
import io.legado.app.help.readaloud.cast.AiCastAutoStore
import io.legado.app.help.readaloud.cast.AiCastPresetStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Owned by the playback service, including notification-only/background playback. */
class ReadAloudAutoCast(
    parentScope: CoroutineScope,
    private val bookSession: ReadAloudBookSession,
    private val useCase: AiCastAssignUseCase,
    private val onCurrentChapterAssigned: () -> Unit,
) {
    private val job = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + job)
    private val playing = MutableStateFlow(false)
    private val scheduler = AiCastAutoScheduler(scope, ::assignMissing) { _, index, error ->
        AppLog.put("自动分配角色失败（第 ${index + 1} 章）：${error.localizedMessage}", error)
    }

    init {
        scope.launch {
            combine(bookSession.state, AiCastAutoStore.settings, playing) { session, settings, active ->
                AiCastAutoScheduler.Request(
                    bookUrl = session.book?.bookUrl.orEmpty(),
                    chapterIndex = session.chapterIndex,
                    chapterTotal = session.book?.totalChapterNum ?: 0,
                    aheadChapters = settings.aheadChapters,
                    active = active && settings.enabled,
                )
            }.collect(scheduler::update)
        }
    }

    fun setPlaying(value: Boolean) {
        playing.value = value
        if (!value) {
            val snapshot = bookSession.state.value
            scheduler.update(AiCastAutoScheduler.Request(
                snapshot.book?.bookUrl.orEmpty(), snapshot.chapterIndex,
                snapshot.book?.totalChapterNum ?: 0, active = false,
            ))
        }
    }

    fun stop() {
        job.cancel()
    }

    private suspend fun assignMissing(bookUrl: String, index: Int) {
        val book = bookSession.book?.takeIf { it.bookUrl == bookUrl }?.copy() ?: return
        val settings = AiCastAutoStore.settings.value
        var failure: String? = null
        val assigned = withContext(Dispatchers.IO) {
            useCase.execute(
                book = book, startChapter = index, chapterCount = 1, reassign = false,
                presetId = settings.presetId,
                reasoningLevel = AiCastPresetStore.savedReasoningLevel(),
                assignmentMode = AiCastPresetStore.savedRoleAssignmentMode(),
                automatic = true,
                onProgress = { _, _, _, _, error -> failure = error },
            ).getOrThrow()
        }
        currentCoroutineContext().ensureActive()
        failure?.let { error(it) }
        if (assigned > 0) {
            withContext(Dispatchers.Main) { postEvent(EventBus.REFRESH_BOOK_CONTENT, true) }
        }
        if (assigned > 0 && playing.value && AiCastAutoStore.settings.value.enabled &&
            bookSession.owns(bookUrl) && bookSession.chapterIndex == index
        ) onCurrentChapterAssigned()
    }
}
