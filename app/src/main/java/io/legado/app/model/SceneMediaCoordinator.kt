package io.legado.app.model

import android.net.Uri
import android.content.Context
import io.legado.app.R
import io.legado.app.data.repository.SceneMediaRepository
import io.legado.app.domain.gateway.SceneMediaSettingsGateway
import io.legado.app.domain.model.SceneMediaKind
import io.legado.app.domain.model.SceneMediaParagraph
import io.legado.app.domain.model.forParagraphImage
import io.legado.app.domain.model.SceneMediaPlacement
import io.legado.app.domain.model.SceneMediaSettings
import io.legado.app.domain.model.SceneMediaStatus
import io.legado.app.feature.reader.core.source.ReaderChapterSource
import io.legado.app.feature.reader.core.semantic.ReaderSemanticLocation
import io.legado.app.feature.reader.core.source.withSceneMedia
import io.legado.app.help.book.isAudio
import io.legado.app.help.book.isImage
import io.legado.app.help.book.isLocalManga
import io.legado.app.help.book.isVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.collections.immutable.toImmutableList

class SceneMediaCoordinator(
    private val settings: SceneMediaSettingsGateway,
    private val repository: SceneMediaRepository,
    private val context: Context,
) {
    private data class Session(val bookUrl: String, val generation: SceneMediaSettings)
    private data class Position(val bookUrl: String?, val index: Int, val count: Int)
    private data class Retry(val position: Position, val generation: SceneMediaSettings, val serial: Long)
    private data class Visible(
        val position: Position,
        val placement: SceneMediaPlacement,
        val assets: List<SceneMediaRepository.Asset>,
        val displayWidthFraction: Float,
        val displayCornerRadiusDp: Float,
        val displayFullPage: Boolean,
        val completionRevision: Long,
    )

    private val positions = ReadBook.snapshot.map { position(it) }.distinctUntilChanged()
    private val changed = MutableStateFlow(0L)
    private val refreshed = MutableStateFlow(0L)
    private val retries = MutableStateFlow<Retry?>(null)
    private var handledRetry = 0L
    private val visible = MutableStateFlow<Visible?>(null)
    private val visibleRevision = MutableStateFlow(0L)
    private val state = MutableStateFlow(SceneMediaStatus())
    private val generationMutex = Mutex()
    private val chapterRetries = HashMap<String, Int>()
    private val readingAnchors = SceneMediaReadingAnchors()
    private var applicationScope: CoroutineScope? = null
    private var manualJob: Job? = null
    private var worker: Job? = null
    val status = state.asStateFlow()
    val revision = visibleRevision.asStateFlow()
    val historyRevision = repository.historyRevision

    suspend fun taskRecords(bookUrl: String? = null) = repository.taskRecords(bookUrl)

    suspend fun allChapterImageChapters(bookUrl: String): List<io.legado.app.feature.reader.chapterimages.ReaderChapterImageChapter> {
        return repository.taskRecords(bookUrl)
            .filter { it.assets.any { asset -> asset.previewUri != null && asset.kind == SceneMediaKind.IMAGE } }
            .map { task ->
                io.legado.app.feature.reader.chapterimages.ReaderChapterImageChapter(
                    chapterIndex = task.chapterIndex,
                    title = task.chapterTitle,
                    semanticContent = "",
                    images = task.assets.filter { it.previewUri != null && it.kind == SceneMediaKind.IMAGE }
                        .map { asset ->
                            io.legado.app.feature.reader.chapterimages.ReaderChapterImage(
                                source = "legado-scene-poster:${asset.id}",
                                chapterPosition = 0,
                                chapterIndex = task.chapterIndex,
                                chapterTitle = task.chapterTitle,
                            )
                        }.toImmutableList(),
                )
            }
            .filter { it.images.isNotEmpty() }
            .distinctBy { it.chapterIndex }
            .sortedBy { it.chapterIndex }
    }

    suspend fun setCharacterAvatar(bookUrl: String, characterId: String, sourceUri: String): Boolean =
        repository.setCharacterAvatar(bookUrl, characterId, sourceUri)

    suspend fun characterAvatarCandidates(bookUrl: String): List<Pair<String, String>> =
        repository.characterAvatarCandidates(bookUrl)

    suspend fun deleteTask(key: String): Boolean {
        val deleted = repository.deleteTask(key)
        if (deleted) {
            changed.update { it + 1 }
            refresh()
        }
        return deleted
    }

    suspend fun clearFinishedTasks(): Int {
        val deleted = repository.deleteAllFinishedTasks()
        if (deleted > 0) {
            changed.update { it + 1 }
            refresh()
        }
        return deleted
    }

    fun observeGeneratedImageChapters(bookUrl: String) = repository.observeGeneratedImageChapters(bookUrl)

    fun refresh() {
        refreshed.update { it + 1 }
    }

    fun retryFailed() = retryCurrentChapter()

    fun retryCurrentChapter() {
        val status = state.value
        val snapshot = ReadBook.snapshot.value
        val bookUrl = status.bookUrl ?: snapshot.bookUrl ?: return
        val chapterIndex = status.chapterIndex ?: snapshot.chapterIndex
        retryChapter(bookUrl, chapterIndex)
    }

    fun retryChapter(bookUrl: String, chapterIndex: Int) {
        val options = settings.settings.value
        if (options.modelId.isBlank()) {
            state.value = SceneMediaStatus(bookUrl = bookUrl, chapterIndex = chapterIndex,
                error = "请先在场景媒体设置中选择图片或视频模型")
            return
        }
        val scope = applicationScope ?: return
        if (manualJob?.isActive == true) return
        manualJob = scope.launch(Dispatchers.IO) {
            try {
                generationMutex.withLock {
                    val book = ReadBook.book?.takeIf { it.bookUrl == bookUrl } ?: return@withLock
                    val chapter = repository.chapters(bookUrl, chapterIndex, chapterIndex).firstOrNull()
                        ?: return@withLock
                    val key = repository.key(chapter, options)
                    if (repository.isSuppressed(key) || repository.task(key).complete) return@withLock
                    state.value = SceneMediaStatus(true, bookUrl, chapter.index, "正在生成第${chapter.index + 1}章")
                    val task = repository.generate(
                        book, ReadBook.bookSource, chapter, key, options, allowRetry = true,
                        canContinue = { ReadBook.book?.bookUrl == bookUrl },
                        onAssetsChanged = assetsChanged(bookUrl, chapter.index, key),
                        allowWhileDisabled = true,
                    )
                    state.value = SceneMediaStatus(bookUrl = bookUrl, chapterIndex = chapter.index,
                        error = io.legado.app.data.repository.ai.safeStoredSceneMediaFailure(task.failure)
                            ?: task.failure?.let { "失败详情不可用，请在生成管理中手动重试" },
                        completedCount = task.assets.size)
                    refresh()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state.value = SceneMediaStatus(bookUrl = bookUrl, chapterIndex = chapterIndex,
                    error = io.legado.app.data.repository.ai.safeSceneMediaFailure("重试场景任务", error))
            }
        }
    }

    /** Explicit image request; it has a separate identity from automatic chapter generation. */
    fun paragraphImagePresets() = settings.settings.value.presets

    fun generateParagraphImage(
        bookUrl: String, chapterIndex: Int, paragraph: SceneMediaParagraph, onMessage: (String) -> Unit,
        selectedPresets: List<io.legado.app.domain.model.SceneMediaPresetEntry>? = null,
    ) {
        val configured = settings.settings.value
        val options = (if (selectedPresets == null) configured else configured.copy(presets = selectedPresets.map { it.copy(enabled = true) }))
            .forParagraphImage(bookUrl)
        if (options.modelId.isBlank()) {
            onMessage(context.getString(R.string.feature_reader_paragraph_image_model))
            return
        }
        val scope = applicationScope ?: run { onMessage(context.getString(R.string.feature_reader_paragraph_image_initializing)); return }
        val book = ReadBook.book?.takeIf { it.bookUrl == bookUrl }
            ?: run { onMessage(context.getString(R.string.feature_reader_paragraph_image_open_book)); return }
        val source = ReadBook.bookSource
        if (manualJob?.isActive == true) { onMessage(context.getString(R.string.feature_reader_paragraph_image_busy)); return }
        manualJob = scope.launch(Dispatchers.IO) {
            try {
                generationMutex.withLock {
                    val chapter = repository.chapters(bookUrl, chapterIndex, chapterIndex).firstOrNull()
                        ?: run { onMessage(context.getString(R.string.feature_reader_paragraph_image_unavailable)); return@withLock }
                    val key = repository.key(chapter, options, paragraph)
                    val existing = repository.task(key)
                    if (repository.isSuppressed(key)) { onMessage(context.getString(R.string.feature_reader_paragraph_image_deleted)); return@withLock }
                    if (existing.complete) { onMessage(context.getString(R.string.feature_reader_paragraph_image_complete)); return@withLock }
                    if (!existing.shouldRun(false)) {
                        onMessage(context.getString(R.string.feature_reader_paragraph_image_retry))
                        return@withLock
                    }
                    state.value = SceneMediaStatus(true, bookUrl, chapter.index, context.getString(R.string.feature_reader_paragraph_image_generating))
                    onMessage(context.getString(R.string.feature_reader_paragraph_image_generating))
                    val task = repository.generate(
                        book, source, chapter, key, options, allowRetry = false,
                        canContinue = { ReadBook.book?.bookUrl == bookUrl },
                        onAssetsChanged = assetsChanged(bookUrl, chapter.index, key),
                        allowWhileDisabled = true, paragraph = paragraph,
                    )
                    val failure = io.legado.app.data.repository.ai.safeStoredSceneMediaFailure(task.failure)
                        ?: task.failure?.let { context.getString(R.string.feature_reader_paragraph_image_failed) }
                    state.value = SceneMediaStatus(bookUrl = bookUrl, chapterIndex = chapterIndex,
                        error = failure, completedCount = task.assets.size)
                    if (failure != null) onMessage(failure)
                    refresh()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val failure = io.legado.app.data.repository.ai.safeSceneMediaFailure("生成选段图片", error)
                state.value = SceneMediaStatus(bookUrl = bookUrl, chapterIndex = chapterIndex, error = failure)
                onMessage(failure)
            }
        }
    }

    suspend fun sceneAssetPath(source: String): String? = withContext(Dispatchers.IO) {
        repository.assetPreviewPath(source.removePrefix("legado-scene-poster:"))
    }

    fun deleteSceneAsset(source: String) {
        val id = source.removePrefix("legado-scene-poster:")
        applicationScope?.launch(Dispatchers.IO) {
            if (repository.deleteAsset(id)) refresh()
        }
    }

    fun regenerateSceneAsset(
        source: String, note: String,
        selectedPresets: List<io.legado.app.domain.model.SceneMediaPresetEntry>,
        onMessage: (String) -> Unit,
    ) {
        val id = source.removePrefix("legado-scene-poster:")
        val scope = applicationScope ?: return
        if (manualJob?.isActive == true) {
            onMessage("已有场景图片任务正在进行")
            return
        }
        manualJob = scope.launch(Dispatchers.IO) {
            try {
                generationMutex.withLock {
                    val existing = repository.assetHandle(id)
                        ?: run { onMessage("图片不存在或正在生成"); return@withLock }
                    val bookUrl = existing.task.bookUrl
                    val book = ReadBook.book?.takeIf { it.bookUrl == bookUrl }
                        ?: run { onMessage("请先打开此书"); return@withLock }
                    val chapter = repository.chapters(bookUrl, existing.task.chapterIndex, existing.task.chapterIndex).firstOrNull()
                        ?: run { onMessage("章节内容不可用"); return@withLock }
                    if (ReadBook.book?.bookUrl != bookUrl) {
                        onMessage("请先打开此书")
                        return@withLock
                    }
                    val regenerationSource = ReadBook.bookSource
                    val handle = repository.prepareAssetRegeneration(id, note, selectedPresets)
                        ?: run { onMessage("图片不存在或正在生成"); return@withLock }
                    // Remove the old decoration while the replacement is still pending.
                    changed.update { it + 1 }
                    refresh()
                    val options = handle.task.generationSettings ?: settings.settings.value.effectiveForBook(bookUrl)
                    val task = repository.generate(
                        book, regenerationSource, chapter, handle.key, options, allowRetry = true,
                        canContinue = { ReadBook.book?.bookUrl == bookUrl },
                        onAssetsChanged = assetsChanged(bookUrl, chapter.index, handle.key),
                        allowWhileDisabled = true, paragraph = handle.task.paragraph,
                    )
                    if (task.failure != null) onMessage(task.failure!!)
                    refresh()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onMessage(io.legado.app.data.repository.ai.safeSceneMediaFailure("重新生成图片", error))
            }
        }
    }

    fun retryTask(taskKey: String) {
        val scope = applicationScope ?: return
        if (manualJob?.isActive == true) return
        manualJob = scope.launch(Dispatchers.IO) {
            try {
                generationMutex.withLock {
                    if (repository.isSuppressed(taskKey)) return@withLock
                    val pending = repository.task(taskKey)
                    val bookUrl = pending.bookUrl.takeIf(String::isNotBlank) ?: return@withLock
                    val chapterIndex = pending.chapterIndex.takeIf { it >= 0 } ?: return@withLock
                    if (pending.complete || !pending.retryable || pending.failure == null) return@withLock
                    val book = ReadBook.book?.takeIf { it.bookUrl == bookUrl } ?: run {
                        state.value = SceneMediaStatus(bookUrl = bookUrl, chapterIndex = chapterIndex,
                            error = "请先打开此书，再从阅读器场景管理中重试")
                        return@withLock
                    }
                    val liveOptions = settings.settings.value.effectiveForBook(bookUrl)
                    val options = (pending.generationSettings ?: liveOptions)
                        .copy(imageTimeoutSeconds = liveOptions.imageTimeoutSeconds)
                    if (options.modelId.isBlank()) return@withLock
                    val chapter = repository.chapters(bookUrl, chapterIndex, chapterIndex).firstOrNull()
                        ?: return@withLock
                    if (!repository.matchesTaskIdentity(chapter, taskKey, options, pending.paragraph)) {
                        state.value = SceneMediaStatus(bookUrl = bookUrl, chapterIndex = chapterIndex,
                            error = "本章或配置已变化，请在当前设置下重新生成")
                        return@withLock
                    }
                    state.value = SceneMediaStatus(true, bookUrl, chapter.index, "正在重试第${chapter.index + 1}章")
                    val task = repository.generate(
                        book, ReadBook.bookSource, chapter, taskKey, options, allowRetry = true,
                        canContinue = { ReadBook.book?.bookUrl == bookUrl },
                        onAssetsChanged = assetsChanged(bookUrl, chapter.index, taskKey),
                        allowWhileDisabled = true, paragraph = pending.paragraph,
                    )
                    state.value = SceneMediaStatus(bookUrl = bookUrl, chapterIndex = chapter.index,
                        error = task.failure, completedCount = task.assets.size)
                    refresh()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state.value = SceneMediaStatus(error = io.legado.app.data.repository.ai.safeSceneMediaFailure("重试场景任务", error))
            }
        }
    }

    @Synchronized
    fun start(scope: CoroutineScope): Job {
        worker?.takeIf { it.isActive }?.let { return it }
        applicationScope = scope
        return scope.launch(Dispatchers.IO) {
            launch {
                combine(positions, settings.settings, changed, refreshed, repository.historyRevision) { position, options, _, _, _ -> position to options }
                    .collectLatest { (position, options) ->
                        val next = runCatching { getVisible(position, options) }.getOrNull()
                        currentCoroutineContext().ensureActive()
                        if (next != visible.value) {
                            visible.value = next
                            visibleRevision.update { it + 1 }
                        }
                    }
            }
            combine(positions, settings.settings) { position, options ->
                position.bookUrl?.takeIf { options.enabled && options.modelId.isNotBlank() }?.let { bookUrl ->
                    Session(bookUrl, options.generationSettings(bookUrl))
                }
            }.distinctUntilChanged().collectLatest { session ->
                if (session == null) {
                    state.value = SceneMediaStatus()
                } else {
                    runSession(session)
                }
            }
        }.also { worker = it }
    }

    private suspend fun runSession(session: Session) {

        // Wake only the existing session; no retry escapes its book/configuration lifetime.
        val retryPulse = flow {
            while (true) {
                emit(Unit)
                delay(15_000L)
            }
        }
        combine(positions, settings.settings.map { it.lookahead }.distinctUntilChanged(), retries, refreshed, retryPulse) { position, lookahead, retry, _, _ ->
            Triple(position, lookahead, retry)
        }.collect { (position, lookahead, retry) ->
            if (position.bookUrl != session.bookUrl) return@collect
            val allowRetry = retry != null && retry.serial > handledRetry &&
                retry.position.bookUrl == position.bookUrl && retry.position.index == position.index &&
                retry.generation == session.generation
            if (retry != null) handledRetry = maxOf(handledRetry, retry.serial)
            try {
                generationMutex.withLock {
                    fillWindow(session, position, lookahead, allowRetry)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                state.value = SceneMediaStatus(bookUrl = position.bookUrl, chapterIndex = position.index,
                    error = io.legado.app.data.repository.ai.safeSceneMediaFailure("更新场景任务", error))
            }
        }
    }

    private suspend fun fillWindow(session: Session, position: Position, lookahead: Int, retry: Boolean) {
        val book = ReadBook.book?.takeIf { it.bookUrl == session.bookUrl } ?: return
        if (book.isAudio || book.isImage || book.isVideo || book.isLocalManga) return
        val source = ReadBook.bookSource
        if (repository.worldStyle(book.bookUrl) == null && position.index >= 0) {
            runCatching { repository.generateWorldStyle(book.bookUrl, position.index) }
        }
        var completed = 0
        var failure: String? = null
        var failureChapterIndex: Int? = null
        var retryAvailable = retry
        // 优先预处理下一章；当前章通常已经进入显示路径，提前处理下一章可避免翻页瞬间刷新。
        val first = (position.index + 1).coerceAtLeast(0)
        val last = minOf(position.index.toLong() + lookahead + 1L, position.count.toLong() - 1).toInt()
        val chapters = if (last >= first) repository.chapters(book.bookUrl, first, last) else emptyList()

        fun stillCurrent(): Boolean {
            val now = position(ReadBook.snapshot.value)
            val options = settings.settings.value
            return options.enabled && options.generationSettings(book.bookUrl) == session.generation &&
                now == position && options.lookahead == lookahead
        }

        // Strict chapter order: the next chapter only starts after this one is finished. A failing
        // chapter is retried here until the reader turns the page, so generation never skips ahead.
        generation@ for (chapter in chapters.sortedBy { it.index }) {
            if (!stillCurrent()) break
            // Locked (unpaid VIP) chapters have no readable text: comments still work, but there is
            // nothing to illustrate, so do not spend a paid call or block the chapters after it.
            if (chapter.isVip && !chapter.isPay) continue@generation
            val key = repository.key(chapter, session.generation)
            if (repository.isSuppressed(key)) continue
            var attempt = 0
            while (true) {
                if (!stillCurrent()) break@generation
                val existing = repository.task(key)
                if (existing.complete && existing.assets.isNotEmpty()) {
                    completed++
                    break
                }
                val explicitRetry = retryAvailable && existing.failure != null && existing.retryable
                if (explicitRetry) retryAvailable = false
                val automaticRetry = attempt == 0 && repository.claimPrefetchRetry(key)
                val chapterRetry = existing.failure != null && existing.retryable &&
                    chapterAttempts(key) < MAX_CHAPTER_ATTEMPTS
                val mayRetry = explicitRetry || automaticRetry || attempt > 0 || chapterRetry
                val options = settings.settings.value
                val task = if (!existing.shouldRun(mayRetry)) existing else {
                    state.value = SceneMediaStatus(true, position.bookUrl, position.index, "正在生成场景媒体", completedCount = completed)
                    countChapterAttempt(key)
                    chapters.firstOrNull { it.index > chapter.index }?.let { nextChapter ->
                        val nextKey = repository.key(nextChapter, session.generation)
                        val nextTask = repository.task(nextKey)
                        if (nextTask.plans.isNullOrEmpty() && !nextTask.inFlight && !repository.isSuppressed(nextKey)) {
                            applicationScope?.launch {
                                runCatching {
                                    repository.generate(
                                        book, source, nextChapter, nextKey, options, allowRetry = false,
                                        canContinue = { stillCurrent() },
                                        onAssetsChanged = {},
                                        allowWhileDisabled = false,
                                        prepareOnly = true,
                                    )
                                }
                            }
                        }
                    }
                    repository.generate(
                        book, source, chapter, key, options, mayRetry,
                        canContinue = {
                            val now = position(ReadBook.snapshot.value)
                            val live = settings.settings.value
                            live.enabled && live.generationSettings(book.bookUrl) == session.generation &&
                                now.bookUrl == session.bookUrl && chapter.index > now.index &&
                                chapter.index.toLong() <= now.index.toLong() + live.lookahead + 1L
                        },
                        onAssetsChanged = assetsChanged(session.bookUrl, chapter.index, key, refreshCurrentPage = false),
                    )
                }
                if (task.complete && task.assets.isNotEmpty()) {
                    completed++
                    synchronized(chapterRetries) { chapterRetries.remove(key) }
                    break
                }
                // Not complete and no failure means the pass was paused/cancelled: stop here
                // instead of moving on to the next chapter.
                val stored = task.failure ?: break@generation
                val safeFailure = io.legado.app.data.repository.ai.safeStoredSceneMediaFailure(stored)
                    ?: "失败详情不可用，请在生成管理中手动重试"
                failure = "第${chapter.index + 1}章：$safeFailure"
                failureChapterIndex = chapter.index
                // A cancelled or paused pass is not a failure to retry.
                if (!task.retryable) break@generation
                attempt++
                if (attempt >= CHAPTER_RETRY_ATTEMPTS || chapterAttempts(key) >= MAX_CHAPTER_ATTEMPTS) {
                    break@generation
                }
                state.value = SceneMediaStatus(bookUrl = position.bookUrl, chapterIndex = chapter.index,
                    error = failure, completedCount = completed)
                delay(CHAPTER_RETRY_DELAY_MS)
            }
        }
        state.value = SceneMediaStatus(bookUrl = position.bookUrl, chapterIndex = failureChapterIndex ?: position.index,
            error = failure, completedCount = completed)
        position.bookUrl?.let { repository.scheduleIdleSupportingCharacterBackfill(it, position.index) }
    }

    /** Attempt counters keep an unattended reader from retrying one chapter forever. */
    private fun chapterAttempts(key: String): Int = synchronized(chapterRetries) { chapterRetries[key] ?: 0 }

    private fun countChapterAttempt(key: String) = synchronized(chapterRetries) {
        chapterRetries[key] = (chapterRetries[key] ?: 0) + 1
        if (chapterRetries.size > 200) chapterRetries.clear()
    }

    /** Capture only outputs completed by this call, never old assets loaded from disk. */
    private fun assetsChanged(
         bookUrl: String,
         chapterIndex: Int,
         key: String,
         refreshCurrentPage: Boolean = true,
     ): () -> Unit {
        val known = repository.task(key).assets.mapTo(mutableSetOf()) { it.id }
        return {
            val completed = repository.task(key).assets.filter { known.add(it.id) }
            ReadBook.sceneMediaReadingAnchor(bookUrl, chapterIndex)?.let { anchor ->
                completed.filter { it.paragraphStart == null }.forEach { asset ->
                    repository.imageUri(asset)?.let { source ->
                        readingAnchors.remember(bookUrl, chapterIndex, source, anchor)
                    }
                }
            }
            if (refreshCurrentPage && ReadBook.snapshot.value.chapterIndex == chapterIndex) {
                changed.update { it + 1 }
            }
        }
    }

    private suspend fun getVisible(position: Position, options: SceneMediaSettings): Visible? {
        readingAnchors.onBookChanged(position.bookUrl)
        val bookUrl = position.bookUrl ?: return null
        val assets = repository.chapterAssets(bookUrl, position.index)
            .filter { repository.imageUri(it) != null }
        return Visible(position, options.placement, assets, options.displayWidthFraction,
            options.displayCornerRadiusDp, options.displayFullPage, readingAnchors.revision)
    }

    suspend fun decorate(bookUrl: String, chapterIndex: Int, source: ReaderChapterSource): ReaderChapterSource {
        if (source.chapterIndex != chapterIndex) return source
        val assets = repository.chapterAssets(bookUrl, chapterIndex)
        readingAnchors.onBookChanged(ReadBook.book?.bookUrl)
        val presentation = settings.settings.value
        return source.withSceneMedia(
            presentation.placement,
            assets.mapNotNull { asset ->
                val uri = repository.imageUri(asset) ?: return@mapNotNull null
                val action = if (asset.kind == SceneMediaKind.VIDEO) "$VIDEO_PREFIX${asset.id}" else null
                Triple(asset.anchor, uri, action)
            },
            paragraphStarts = assets.mapNotNull { asset ->
                val start = asset.paragraphStart ?: return@mapNotNull null
                val uri = repository.imageUri(asset) ?: return@mapNotNull null
                uri to start
            }.toMap(),
            paragraphTexts = assets.mapNotNull { asset ->
                val text = asset.paragraphText ?: return@mapNotNull null
                val uri = repository.imageUri(asset) ?: return@mapNotNull null
                uri to text
            }.toMap(),
            displayWidthFraction = presentation.displayWidthFraction,
            cornerRadiusPx = presentation.displayCornerRadiusDp * context.resources.displayMetrics.density,
            fullPage = presentation.displayFullPage,
            completedPositions = readingAnchors.positions(bookUrl, chapterIndex, source.semanticContent),
        )
    }

    fun videoUri(action: String): Uri? {
        if (!action.startsWith(VIDEO_PREFIX)) return null
        val id = action.removePrefix(VIDEO_PREFIX)
        val asset = currentVisible()?.assets?.firstOrNull { it.id == id } ?: return null
        return repository.videoUri(asset)
    }

    private fun currentVisible(): Visible? {
        val live = position(ReadBook.snapshot.value)
        if (live.bookUrl == null) return null
        return visible.value?.takeIf {
            live.bookUrl == it.position.bookUrl && live.index == it.position.index
        }
    }

    private fun position(snapshot: LegacyReaderSnapshot) = Position(snapshot.bookUrl, snapshot.chapterIndex, snapshot.chapterCount)

    private companion object {
        const val VIDEO_PREFIX = "legado-scene-video:"

        /** Keep hammering the current chapter at this cadence, never skipping to the next one. */
        const val CHAPTER_RETRY_DELAY_MS = 5_000L
        const val CHAPTER_RETRY_ATTEMPTS = 3

        /** Hard stop so an unattended reader cannot bill the same chapter without end. */
        const val MAX_CHAPTER_ATTEMPTS = 20
    }
}

/** A visual insertion boundary after the first current glyph; body coordinates stay untouched. */
internal data class SceneMediaReadingAnchor(val content: String, val position: Int) {
    companion object {
        fun after(content: String, readPosition: Int): SceneMediaReadingAnchor {
            val start = ReaderSemanticLocation.clampOffset(content, readPosition)
            val end = if (start < content.length) start + Character.charCount(content.codePointAt(start)) else start
            return SceneMediaReadingAnchor(content, end)
        }
    }
}

/** Session-only: reopening/background results follow the plot, repeated refreshes never re-anchor. */
internal class SceneMediaReadingAnchors {
    private data class Key(val chapterIndex: Int, val source: String)
    private var bookUrl: String? = null
    private val anchors = mutableMapOf<Key, SceneMediaReadingAnchor>()
    private var serial = 0L
    val revision: Long get() = synchronized(this) { serial }

    @Synchronized
    fun onBookChanged(bookUrl: String?) {
        if (this.bookUrl == bookUrl) return
        this.bookUrl = bookUrl
        anchors.clear()
        serial++
    }

    @Synchronized
    fun remember(bookUrl: String, chapterIndex: Int, source: String, anchor: SceneMediaReadingAnchor) {
        onBookChanged(bookUrl)
        if (anchors.putIfAbsent(Key(chapterIndex, source), anchor) == null) serial++
    }

    @Synchronized
    fun positions(bookUrl: String, chapterIndex: Int, content: String): Map<String, Int> =
        if (this.bookUrl != bookUrl) emptyMap() else anchors.entries.mapNotNull { (key, anchor) ->
            if (key.chapterIndex == chapterIndex && anchor.content == content) key.source to anchor.position else null
        }.toMap()
}
