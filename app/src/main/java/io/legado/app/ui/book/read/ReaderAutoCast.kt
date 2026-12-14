package io.legado.app.ui.book.read

import io.legado.app.constant.AppLog
import io.legado.app.constant.EventBus
import io.legado.app.help.readaloud.cast.AiCastAssignUseCase
import io.legado.app.help.readaloud.cast.AiCastAutoStore
import io.legado.app.help.readaloud.cast.AiCastPresetStore
import io.legado.app.help.readaloud.cast.CastAssignmentStore
import io.legado.app.model.ReadBook
import io.legado.app.service.BaseReadAloudService
import io.legado.app.utils.postEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 翻页即补分角色：不朗读时也按「设置里开启自动分配」滚动补齐当前章。
 *
 * 朗读进行中由 [io.legado.app.service.readaloud.ReadAloudAutoCast] 负责（服务侧，按播放进度与
 * 「提前 N 章」补），这里直接让路，避免同一章重复计费。
 */
class ReaderAutoCast(
    private val scope: CoroutineScope,
    private val useCase: AiCastAssignUseCase,
) {
    private var job: Job? = null

    fun start() {
        scope.launch {
            ReadBook.snapshot
                .map { (it.bookUrl ?: "") to it.chapterIndex }
                .distinctUntilChanged()
                .collect { (bookUrl, chapterIndex) -> assign(bookUrl, chapterIndex) }
        }
    }

    private fun assign(bookUrl: String, chapterIndex: Int) {
        if (bookUrl.isBlank() || !AiCastAutoStore.settings.value.readingEnabled) return
        if (BaseReadAloudService.isRun) return
        job?.cancel()
        job = scope.launch {
            val already = withContext(Dispatchers.IO) {
                runCatching { CastAssignmentStore.labelsForChapter(bookUrl, chapterIndex) }
                    .getOrDefault(emptyMap())
            }
            if (already.isNotEmpty()) return@launch
            val book = ReadBook.book?.takeIf { it.bookUrl == bookUrl }?.copy() ?: return@launch
            if (chapterIndex !in 0 until book.totalChapterNum) return@launch
            val settings = AiCastAutoStore.settings.value
            val ahead = settings.aheadChapters.coerceIn(0, 100)
            val endChapter = (chapterIndex + ahead).coerceAtMost(book.totalChapterNum - 1)
            val missing = withContext(Dispatchers.IO) {
                (chapterIndex..endChapter).filter { index ->
                    runCatching { CastAssignmentStore.labelsForChapter(bookUrl, index) }
                        .getOrDefault(emptyMap()).isEmpty()
                }
            }
            if (missing.isEmpty()) return@launch
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    useCase.execute(
                        book = book,
                        startChapter = missing.first(),
                        chapterCount = missing.last() - missing.first() + 1, 
                        reassign = false,
                        presetId = settings.presetId,
                        reasoningLevel = AiCastPresetStore.savedReasoningLevel(),
                        assignmentMode = AiCastPresetStore.savedRoleAssignmentMode(),
                        automatic = true,
                        onProgress = { _, _, _, _, error ->
                            error?.let { AppLog.put("阅读时自动分配角色失败：$it") }
                        },
                    ).getOrThrow()
                }
            }
            val assigned = result.getOrDefault(0)
            if (assigned > 0) {
                // 让正文重新取一次已分配标记；不打断当前阅读位置。
                withContext(Dispatchers.Main) { postEvent(EventBus.REFRESH_BOOK_CONTENT, true) }
            }
        }
    }
}
