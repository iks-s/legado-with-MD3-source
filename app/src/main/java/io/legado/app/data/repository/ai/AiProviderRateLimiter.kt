package io.legado.app.data.repository.ai

import io.legado.app.domain.model.AiHttpException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

internal object AiProviderRateLimiter {
    private data class State(val mutex: Mutex = Mutex(), var nextAt: Long = 0L, var cooldownUntil: Long = 0L, var inFlight: Int = 0, var penalty: Int = 0)
    private val states = ConcurrentHashMap<String, State>()

    suspend fun <T> run(key: String, kind: String, block: suspend () -> T): T {
        val state = states.getOrPut("$key:$kind") { State() }
        acquire(state, kind)
        return try {
            block().also { success(state) }
        } catch (error: Exception) {
            failure(state, error)
            throw error
        } finally {
            state.mutex.withLock { state.inFlight = (state.inFlight - 1).coerceAtLeast(0) }
        }
    }

    private suspend fun acquire(state: State, kind: String) {
        while (true) {
            val wait = state.mutex.withLock {
                val now = System.currentTimeMillis()
                val baseGap = if (kind == "image") 1_500L else 500L
                val concurrency = if (kind == "image") 2 else 4
                val blocked = maxOf(state.nextAt, state.cooldownUntil)
                if (now >= blocked && state.inFlight < concurrency) {
                    state.inFlight++
                    state.nextAt = now + baseGap
                    0L
                } else maxOf(50L, blocked - now)
            }
            if (wait == 0L) return
            delay(wait.coerceAtMost(30_000L))
        }
    }

    private fun success(state: State) {
        // Successful requests gradually remove only the local penalty; they never create bursts.
        state.penalty = (state.penalty - 1).coerceAtLeast(0)
    }

    private fun failure(state: State, error: Exception) {
        val code = (error as? AiHttpException)?.statusCode ?: (error as? SceneMediaHttpException)?.statusCode
        if (code == 403 || code == 429) {
            state.penalty = (state.penalty + 1).coerceAtMost(6)
            val cooldown = (30_000L shl state.penalty.coerceAtMost(4)).coerceAtMost(15 * 60_000L)
            state.cooldownUntil = System.currentTimeMillis() + cooldown
            state.nextAt = state.cooldownUntil
        }
    }
}
