package io.legado.app.ui.book.read

import io.legado.app.constant.AppLog
import io.legado.app.help.readaloud.cast.AiCastAssignUseCase
import io.legado.app.help.readaloud.cast.AiCastAutoStore
import io.legado.app.help.readaloud.cast.AiCastPresetStore
import io.legado.app.help.readaloud.cast.CastAssignmentStore
import io.legado.app.model.ReadBook
import io.legado.app.service.BaseReadAloudService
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
            val book = ReadBook.book?.takeIf { it.bookUrl == bookUrl }?.copy() ?: return@launch
            if (chapterIndex !in 0 until book.totalChapterNum) return@launch
            val settings = AiCastAutoStore.settings.value
            val ahead = settings.aheadChapters.coerceIn(0, 100)
            val firstChapter = chapterIndex + 1
            if (ahead == 0 || firstChapter >= book.totalChapterNum) return@launch
            val endChapter = (chapterIndex + ahead).coerceAtMost(book.totalChapterNum - 1)
            val missing = withContext(Dispatchers.IO) {
                (firstChapter..endChapter).filter { index ->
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
            // 新章节的自动分配只提前写入数据库；阅读页在下一章节进入时自然读取新标记，
            // 不对当前页面发送 refresh，避免第一页重新构建和朗读从头开始。
        }
    }
}
