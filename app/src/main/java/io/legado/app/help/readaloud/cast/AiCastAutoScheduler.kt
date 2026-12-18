package io.legado.app.help.readaloud.cast

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** One rolling worker per playback service. Call update/stop on the service's main dispatcher. */
class AiCastAutoScheduler(
    private val scope: CoroutineScope,
    private val assignMissing: suspend (bookUrl: String, chapterIndex: Int) -> Unit,
    private val onError: (bookUrl: String, chapterIndex: Int, error: Throwable) -> Unit = { _, _, _ -> },
) {
    data class Request(
        val bookUrl: String,
        val chapterIndex: Int,
        val chapterTotal: Int,
        val aheadChapters: Int = 5,
        val active: Boolean = true,
        val assignBgm: Boolean = false,
    ) {
        /** Prefetch only chapters after the one currently being read, so role changes cannot restart it. */
        val range: IntRange get() {
            val first = chapterIndex + 1
            val last = minOf(chapterTotal - 1, chapterIndex + aheadChapters.coerceIn(0, 100))
            return if (chapterIndex < 0 || chapterTotal <= 0 || first > last) IntRange.EMPTY else first..last
        }
    }

    private class Session(val bookUrl: String) {
        val attempted = mutableSetOf<Int>()
    }
    private var session: Session? = null
    private var request: Request? = null
    private var worker: Job? = null
    private var inFlight: Int? = null
    private var workerToken: Any? = null

    private fun cancelWorker() {
        inFlight?.let { session?.attempted?.remove(it) }
        workerToken = null
        worker?.cancel()
        worker = null
        inFlight = null
    }

    fun update(next: Request) {
        if (session?.bookUrl != next.bookUrl) {
            stop()
            session = Session(next.bookUrl)
        }
        val previous = request
        request = next
        if (previous != null && previous.assignBgm != next.assignBgm) {
            // Revisit this rolling range; completed role/BGM ledgers prevent duplicate paid work.
            session?.attempted?.removeAll(next.range.toSet())
        }
        if (!next.active || next.bookUrl.isBlank() || next.range.isEmpty()) {
            cancelWorker()
            return
        }
        // Natural chapter advance keeps the existing request; do not discard a nearly finished AI call.
        val advancedOneChapter = previous?.bookUrl == next.bookUrl &&
            next.chapterIndex == previous.chapterIndex + 1
        val rangeChanged = previous?.range != next.range
        if (rangeChanged && !advancedOneChapter && inFlight?.let { it !in next.range } == true) {
            cancelWorker()
        }
        if (worker?.isActive == true) return
        val captured = session ?: return
        val token = Any().also { workerToken = it }
        worker = scope.launch {
            while (session === captured && workerToken === token) {
                val latest = request?.takeIf { it.active && it.bookUrl == captured.bookUrl } ?: break
                val index = latest.range.firstOrNull { it !in captured.attempted } ?: break
                captured.attempted += index
                inFlight = index
                try {
                    assignMissing(captured.bookUrl, index)
                    currentCoroutineContext().ensureActive()
                } catch (error: CancellationException) {
                    if (workerToken === token) captured.attempted -= index
                    throw error
                } catch (error: Exception) {
                    // A failed chapter is attempted once per playback session, not on every progress tick.
                    if (session === captured) onError(captured.bookUrl, index, error)
                } finally {
                    if (session === captured && workerToken === token && inFlight == index) inFlight = null
                }
            }
        }
    }

    fun stop() {
        cancelWorker()
        request = null
        session = null
    }
}
