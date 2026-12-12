package io.legado.app.model

import io.legado.app.domain.gateway.AiCommentGateway
import io.legado.app.domain.model.AiCommentBatchRequest
import io.legado.app.domain.model.AiCommentContextScope
import io.legado.app.domain.model.AiCommentTarget
import io.legado.app.feature.reader.core.source.readerAiCommentParagraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/** App lifetime owner: automatic generation continues when the discussion panel is closed. */
class AiCommentCoordinator internal constructor(
    private val gateway: AiCommentGateway,
    private val requests: Flow<AiCommentBatchRequest>,
) {
    constructor(gateway: AiCommentGateway) : this(gateway, readerAutomaticRequests())

    private var worker: Job? = null

    @Synchronized
    fun start(scope: CoroutineScope): Job {
        worker?.takeIf { it.isActive }?.let { return it }
        return scope.launch {
            gateway.autoGenerate.collectLatest { enabled ->
                if (!enabled) return@collectLatest
                requests.distinctUntilChangedBy(::automaticRange).conflate().collect { request ->
                    try {
                        gateway.generateBatch(request)
                        // Pre-generate the chapter after the one being read so turning the page
                        // already finds its comments; a failure here is not user-visible.
                        prefetchFollowingChapter(request)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Repository persists the attempt before any provider call. Never retry from position emissions.
                    }
                }
            }
        }.also { worker = it }
    }

    /**
     * Next chapter's comments, generated while the reader is still on the current one.
     *
     * Only the immediately following chapter is prefetched: further ahead the reader may already
     * have changed direction, and every prefetch is a paid request. The repository de-duplicates by
     * chapter attempt key, so re-entering a chapter never bills twice.
     */
    private suspend fun prefetchFollowingChapter(request: AiCommentBatchRequest) {
        val current = request.targets.firstOrNull() ?: return
        val input = ReadBook.readerChapterInputWindow.next ?: return
        if (input.book.bookUrl != current.bookUrl) return
        if (input.chapter.index != current.chapterIndex + 1) return
        val targets = chapterTargets(input) ?: return
        gateway.generateBatch(
            AiCommentBatchRequest(targets, AiCommentContextScope.FULL_CHAPTER, null, automatic = true),
        )
    }
}

private data class AutomaticRange(val bookUrl: String?, val chapter: Int?)

private fun automaticRange(request: AiCommentBatchRequest): AutomaticRange {
    val first = request.targets.minByOrNull { it.paragraphOrdinal ?: 0 }
    return AutomaticRange(first?.bookUrl, first?.chapterIndex)
}

private fun chapterTargets(input: io.legado.app.model.reader.ReaderChapterInput): List<AiCommentTarget>? {
    val source = input.source
    if (source.paragraphs.isEmpty()) return null
    return source.paragraphs.mapNotNull { paragraph ->
        if (paragraph.start < 0 || paragraph.endExclusive > source.semanticContent.length ||
            paragraph.endExclusive <= paragraph.start
        ) return@mapNotNull null
        val text = source.semanticContent.substring(paragraph.start, paragraph.endExclusive).trim()
        if (text.isBlank()) null else AiCommentTarget(
            input.book.bookUrl, input.book.name, input.chapter.index, paragraph.ordinal,
            paragraph.start, text, paragraph.ordinal,
        )
    }.ifEmpty { null }
}

private fun readerAutomaticRequests(): Flow<AiCommentBatchRequest> = flow {
    var previousRange: AutomaticRange? = null
    while (true) {
        val snapshot = ReadBook.snapshot.value
        val input = ReadBook.readerChapterInputWindow.current
        // Chapter input is not a Flow and may arrive after the last position emission.
        // Only use the input after matching both book and chapter, including on first enable.
        if (snapshot.bookUrl != null && input != null &&
            input.book.bookUrl == snapshot.bookUrl && input.chapter.index == snapshot.chapterIndex
        ) {
            val source = input.source
            val focus = readerAiCommentParagraph(source, snapshot.chapterPos)?.ordinal
            val range = AutomaticRange(snapshot.bookUrl, snapshot.chapterIndex)
            if (range != previousRange) {
                // Whole chapter: the model picks the most interesting paragraphs anywhere in it,
                // instead of the reader only ever commenting on the half it happens to be in.
                val targets = chapterTargets(input)
                if (targets != null) {
                    previousRange = range
                    emit(AiCommentBatchRequest(targets, AiCommentContextScope.FULL_CHAPTER, focus, automatic = true))
                }
            }
        }
        // The producer is conflated while a provider call is active. Finish that paid request,
        // then process the latest range; switching the persistent toggle off cancels both.
        delay(250)
    }
}
