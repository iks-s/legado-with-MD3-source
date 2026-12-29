package io.legado.app.data.repository.ai

import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import kotlin.math.max

private const val MAX_IMAGE_RETRIES = 2
private const val IMAGE_RETRY_MAX_ATTEMPTS = 1 + MAX_IMAGE_RETRIES
private const val IMAGE_RETRY_BASE_DELAY_MS = 10_000L
private const val IMAGE_RETRY_MAX_DELAY_MS = 120_000L

/**
 * Generation retries explicit transient statuses and failures known to occur before connect.
 * [downloadOnly] permits bounded transport IO retries for the idempotent result GET; cancellation
 * and SSL failures remain terminal in both modes.
 */
internal suspend fun <T> retryImageRequest(
    waitBeforeRetry: suspend (Long) -> Unit,
    downloadOnly: Boolean = false,
    keyRotator: KeyRotator? = null,
    block: suspend () -> T,
): T {
    var attempts = 0
    while (attempts < IMAGE_RETRY_MAX_ATTEMPTS) {
        attempts++
        try {
            return block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (!failure.isImageRetryable(downloadOnly, keyRotator)) throw failure
            if (attempts == IMAGE_RETRY_MAX_ATTEMPTS) {
                throw SceneMediaRetryExhaustedException(attempts, failure.safeImageRetryCause())
            }
            val exponential = IMAGE_RETRY_BASE_DELAY_MS * (1L shl (attempts - 1))
            val retryAfter = (failure as? SceneMediaHttpException)?.retryAfterMillis ?: 0L
            val delayMillis = max(exponential, retryAfter).coerceAtMost(IMAGE_RETRY_MAX_DELAY_MS)
            if (keyRotator?.hasMultipleKeys == true) keyRotator.rotate()
            waitBeforeRetry(delayMillis)
        }
    }
    error("Unreachable image retry loop exit")
}

private fun Exception.isImageRetryable(downloadOnly: Boolean, keyRotator: KeyRotator?): Boolean = when (this) {
    is SceneMediaHttpException -> {
        if (statusCode == 401 || statusCode == 403) return keyRotator?.hasMultipleKeys == true
        val permanentIssue = issue in setOf(
            SceneMediaIssue.AUTHENTICATION,
            SceneMediaIssue.PERMISSION,
            SceneMediaIssue.QUOTA,
            SceneMediaIssue.CONTENT_POLICY,
            SceneMediaIssue.INVALID_REQUEST,
            SceneMediaIssue.INVALID_RESPONSE,
            SceneMediaIssue.MODEL_NOT_FOUND,
        )
        !permanentIssue && statusCode in RETRYABLE_IMAGE_HTTP_CODES
    }
    is javax.net.ssl.SSLException -> false
    is UnknownHostException, is ConnectException, is NoRouteToHostException -> true
    is IOException -> downloadOnly
    else -> false
}

internal const val MAX_IMAGE_RETRY_ATTEMPTS = IMAGE_RETRY_MAX_ATTEMPTS

internal class SceneMediaRetryExhaustedException(
    val attempts: Int,
    val finalFailure: String,
) : IOException("Image request retry ended after $attempts attempts")

private fun Exception.safeImageRetryCause(): String =
    safeSceneMediaFailure("图片请求", this).substringAfter("图片请求失败：")

private val RETRYABLE_IMAGE_HTTP_CODES = setOf(429, 502, 503, 504)
