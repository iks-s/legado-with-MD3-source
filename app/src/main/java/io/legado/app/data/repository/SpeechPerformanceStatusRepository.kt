package io.legado.app.data.repository

import io.legado.app.domain.gateway.SpeechPerformanceStatusGateway
import io.legado.app.domain.model.readaloud.SpeechPerformanceProgress
import io.legado.app.domain.model.readaloud.SpeechPerformanceStage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** In-memory status survives settings sheet recreation, but stores no book text on disk. */
class SpeechPerformanceStatusRepository : SpeechPerformanceStatusGateway {
    private val lock = Any()
    private var session = 0L
    private var retryHandler: (suspend (String) -> Unit)? = null
    private var claimedRetryKey: String? = null
    private var ownerRevision = 0L
    private val _progress = MutableStateFlow(SpeechPerformanceProgress())
    override val progress = _progress.asStateFlow()

    override fun beginSession(): Long = synchronized(lock) {
        session++
        ownerRevision++
        retryHandler = null
        claimedRetryKey = null
        _progress.value = SpeechPerformanceProgress()
        session
    }

    override fun publish(session: Long, progress: SpeechPerformanceProgress) = synchronized(lock) {
        if (session == this.session) {
            _progress.value = progress.copy(retryKey = progress.retryKey?.takeIf {
                retryHandler != null && it != claimedRetryKey && progress.stage == SpeechPerformanceStage.Fallback
            })
        }
    }

    override fun registerRetry(session: Long, handler: suspend (String) -> Unit) = synchronized(lock) {
        if (session == this.session) {
            ownerRevision++
            retryHandler = handler
            claimedRetryKey = null
        }
    }

    override suspend fun retry(key: String) {
        var ownerSession = 0L
        var revision = 0L
        var failure: SpeechPerformanceProgress? = null
        val handler = synchronized(lock) {
            if (_progress.value.stage != SpeechPerformanceStage.Fallback ||
                _progress.value.retryKey != key || key == claimedRetryKey
            ) return
            val current = retryHandler ?: return
            ownerSession = session
            revision = ownerRevision
            failure = _progress.value
            claimedRetryKey = key
            _progress.value = _progress.value.copy(retryKey = null)
            current
        }
        // Never hold the repository monitor across a suspend call into the playback owner.
        try {
            handler(key)
        } finally {
            synchronized(lock) {
                val progress = _progress.value
                if (session == ownerSession && ownerRevision == revision && claimedRetryKey == key &&
                    (progress.stage.isRunning || progress.stage == SpeechPerformanceStage.Cancelled ||
                        (progress.stage == SpeechPerformanceStage.Fallback && progress.retryKey == null))
                ) {
                    // A rejected owner, cancellation or an unaccepted call must not consume
                    // the visible failure. A newer session or terminal result always wins.
                    claimedRetryKey = null
                    _progress.value = requireNotNull(failure)
                }
            }
        }
    }

    override fun endSession(session: Long) = synchronized(lock) {
        if (session == this.session) {
            this.session++
            retryHandler = null
            claimedRetryKey = null
            _progress.value = _progress.value.copy(retryKey = null)
            if (_progress.value.stage.isRunning) {
                _progress.value = _progress.value.copy(stage = SpeechPerformanceStage.Cancelled)
            }
        }
    }
}
