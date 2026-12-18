package io.legado.app.ui.book.read

import io.legado.app.constant.AppLog
import io.legado.app.help.readaloud.cast.AiCastAssignUseCase
import io.legado.app.help.readaloud.cast.AiSceneAssignUseCase
import io.legado.app.help.readaloud.cast.BgmAutoStore
import io.legado.app.help.readaloud.cast.BgmSceneStore
import io.legado.app.data.appDb
import io.legado.app.help.readaloud.cast.AiCastAutoStore
import io.legado.app.help.readaloud.cast.AiCastPresetStore
import io.legado.app.help.readaloud.cast.CastAssignmentStore
import io.legado.app.model.ReadBook
import io.legado.app.service.BaseReadAloudService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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
    private val bgmUseCase: AiSceneAssignUseCase,
) {
    private var job: Job? = null

    fun start() {
        scope.launch {
            combine(ReadBook.snapshot, AiCastAutoStore.settings) { snapshot, settings ->
                Triple(snapshot.bookUrl.orEmpty(), snapshot.chapterIndex, settings.readingEnabled to settings.assignBgm)
            }.distinctUntilChanged()
                .collect { (bookUrl, chapterIndex, _) -> assign(bookUrl, chapterIndex) }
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
            val chapterLists = withContext(Dispatchers.IO) {
                val chapters = appDb.bookChapterDao.getChapterList(bookUrl)
                val roleMissing = (firstChapter..endChapter).filter { index ->
                    runCatching { CastAssignmentStore.labelsForChapter(bookUrl, index) }
                        .getOrDefault(emptyMap()).isEmpty()
                }
                val bgmMissing = if (!settings.assignBgm) emptyList() else (firstChapter..endChapter).filter { index ->
                    val url = chapters.getOrNull(index)?.url.orEmpty()
                    if (BgmAutoStore.isComplete(bookUrl, index, url)) return@filter false
                    val alreadyHasBgm = BgmSceneStore.labelsForChapter(bookUrl, index).isNotEmpty()
                    if (alreadyHasBgm) BgmAutoStore.markComplete(bookUrl, index, url)
                    !alreadyHasBgm
                }
                roleMissing to bgmMissing
            }
            val (roleMissing, bgmMissing) = chapterLists
            if (roleMissing.isEmpty() && bgmMissing.isEmpty()) return@launch
            if (roleMissing.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    useCase.execute(
                        book = book,
                        startChapter = roleMissing.first(),
                        chapterCount = roleMissing.last() - roleMissing.first() + 1,
                        onlyChapters = roleMissing,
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
            if (settings.assignBgm) {
                val chapters = withContext(Dispatchers.IO) { appDb.bookChapterDao.getChapterList(bookUrl) }
                for (index in bgmMissing) {
                    val url = chapters.getOrNull(index)?.url.orEmpty()
                    var bgmError: String? = null
                    withContext(Dispatchers.IO) {
                        bgmUseCase.execute(
                            book = book,
                            startChapter = index,
                            chapterCount = 1,
                            reassign = false,
                            reasoningLevel = AiCastPresetStore.savedReasoningLevel(),
                            onProgress = { _, _, _, _, error -> bgmError = error },
                        ).getOrThrow()
                    }
                    bgmError?.let { throw IllegalStateException("阅读时自动分配 BGM 失败：$it") }
                    BgmAutoStore.markComplete(bookUrl, index, url)
                }
            }
            // 新章节的自动分配只提前写入数据库；阅读页在下一章节进入时自然读取新标记，
            // 不对当前页面发送 refresh，避免第一页重新构建和朗读从头开始。
        }
    }
}
