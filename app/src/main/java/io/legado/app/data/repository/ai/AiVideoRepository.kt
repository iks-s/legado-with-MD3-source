package io.legado.app.data.repository.ai

import com.google.gson.JsonObject
import io.legado.app.domain.gateway.AiVideoGateway
import io.legado.app.domain.model.*
import io.legado.app.utils.GSON
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Agnes native async contract. Paid submissions are never retried or redirected. */
class AiVideoRepository(
    suppliedClient: OkHttpClient? = null,
    private val pollIntervalMillis: Long = 1500,
    private val maxPollAttempts: Int = 120,
    private val maxWaitMillis: Long = 600_000,
) : AiVideoGateway {
    init {
        require(pollIntervalMillis >= 0 && maxPollAttempts in 1..600 && maxWaitMillis > 0)
    }

    private val client = (suppliedClient ?: OkHttpClient()).newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS).retryOnConnectionFailure(false)
        .followRedirects(false).followSslRedirects(false).build()

    override suspend fun generate(request: AiVideoRequest): AiVideoResult = withContext(Dispatchers.IO) {
        withTimeoutOrNull(maxWaitMillis) {
            val submitted = parseSceneMediaJson(execute(videoWireRequest(request), MAX_JSON_BYTES))
            // id/task_id identify the task, not the video needed by /agnesapi.
            val videoId = submitted.text("video_id")
                ?: throw SceneMediaLocalException(sceneMediaProviderIssue(submitted) ?: SceneMediaIssue.VIDEO_ID)
            val query = videoPollRequest(request.model, videoId)
            var state = submitted
            var polls = 0
            while (true) {
                when (state.text("status")) {
                    "completed" -> break
                    "failed" -> throw SceneMediaLocalException(sceneMediaProviderIssue(state) ?: SceneMediaIssue.VIDEO_FAILED)
                    "queued", "in_progress" -> Unit
                    else -> throw SceneMediaLocalException(SceneMediaIssue.VIDEO_STATUS)
                }
                if (polls == maxPollAttempts) throw SceneMediaLocalException(SceneMediaIssue.VIDEO_POLL_LIMIT)
                delay(pollIntervalMillis)
                polls++
                try {
                    state = parseSceneMediaJson(execute(query, MAX_JSON_BYTES))
                } catch (error: SceneMediaHttpException) {
                    if (error.statusCode != 429 || polls == maxPollAttempts) throw error
                    // Polling may back off, but the paid POST is never repeated.
                    delay((pollIntervalMillis * 2).coerceAtMost(10_000))
                }
            }
            val url = state.text("url")?.toHttpUrlOrNull()?.takeIf { it.isHttps }
                ?: throw SceneMediaLocalException(SceneMediaIssue.DOWNLOAD_URL)
            // Never forward provider headers or credentials to the output host.
            val bytes = execute(Request.Builder().url(url).build(), MAX_VIDEO_BYTES)
            if (bytes.isEmpty()) throw SceneMediaLocalException(SceneMediaIssue.VIDEO_EMPTY)
            AiVideoResult(bytes)
        } ?: throw SceneMediaLocalException(SceneMediaIssue.VIDEO_TIMEOUT)
    }

    private suspend fun execute(request: Request, limit: Int): ByteArray = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val bytes = response.use {
                        if (!it.isSuccessful) throw it.sceneMediaHttpFailure()
                        if (it.body.contentLength() > limit) throw SceneMediaLocalException(SceneMediaIssue.RESPONSE_TOO_LARGE)
                        val output = ByteArrayOutputStream()
                        it.body.byteStream().use { input ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (output.size() + count > limit) throw SceneMediaLocalException(SceneMediaIssue.RESPONSE_TOO_LARGE)
                                output.write(buffer, 0, count)
                            }
                        }
                        output.toByteArray()
                    }
                    if (continuation.isActive) continuation.resume(bytes)
                } catch (error: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
            }
        })
    }
}

private const val MAX_JSON_BYTES = 1024 * 1024
private const val MAX_VIDEO_BYTES = 128 * 1024 * 1024
private fun JsonObject.text(key: String): String? = get(key)?.takeUnless { it.isJsonNull }?.let {
    if (!it.isJsonPrimitive || !it.asJsonPrimitive.isString) {
        throw SceneMediaLocalException(SceneMediaIssue.INVALID_RESPONSE)
    }
    it.asString.takeIf(String::isNotBlank)
}

internal fun videoWireRequest(request: AiVideoRequest): Request {
    val model = request.model
    require(model.provider.protocol == AiProtocol.AGNES_VIDEOS) { "Unsupported video protocol" }
    require(AiCapability.VIDEO_GENERATION in model.capabilities) { "Model does not support video generation" }
    require(model.modelId in setOf("agnes-video-2.5", "agnes-video-2.5-flash")) { "Unsupported Agnes video model" }
    require(request.prompt.isNotBlank() && request.prompt.length <= 32_000) { "Invalid video prompt" }
    require(request.seconds in 4..12) { "Video duration must be 4 to 12 seconds" }
    require(request.size in setOf("720P", "1080P", "1K", "2K")) { "Unsupported video size" }
    require(model.modelId != "agnes-video-2.5-flash" || request.size == "720P") { "Agnes Flash only supports 720P" }
    require(request.aspectRatio in setOf("21:9", "16:9", "4:3", "1:1", "3:4", "9:16")) { "Unsupported aspect ratio" }
    listOfNotNull(request.firstFrameUrl, request.lastFrameUrl).forEach {
        require(it.toHttpUrl().isHttps) { "Video frames must be public HTTPS URLs" }
    }
    val body = buildMap<String, Any> {
        put("model", model.modelId); put("prompt", request.prompt)
        put("seconds", request.seconds.toString()); put("size", request.size)
        put("aspect_ratio", request.aspectRatio); put("n", 1)
        put("mode", if (request.firstFrameUrl != null || request.lastFrameUrl != null) "keyframe" else "text")
        request.firstFrameUrl?.let { put("first_frame", it) }
        request.lastFrameUrl?.let { put("last_frame", it) }
    }
    return videoAuthenticatedBuilder(model.provider, model.provider.baseUrl.trimEnd('/') + "/videos")
        .post(GSON.toJson(body).toRequestBody("application/json".toMediaType())).build()
}

internal fun videoPollRequest(model: AiModelConfig, videoId: String): Request {
    require(videoId.isNotBlank()) { "Missing video ID" }
    val url = model.provider.baseUrl.toHttpUrl().newBuilder().encodedPath("/agnesapi")
        .query(null).addQueryParameter("video_id", videoId).addQueryParameter("model_name", model.modelId).build()
    return videoAuthenticatedBuilder(model.provider, url.toString()).get().build()
}

private fun videoAuthenticatedBuilder(provider: AiProviderConfig, url: String): Request.Builder {
    require(provider.baseUrl.toHttpUrl().isHttps && provider.apiKey.split(',').any { it.isNotBlank() }) { "Incomplete video provider configuration" }
    val headers = provider.aiRequestHeaders(null, mapOf("Authorization" to "Bearer ${KeyRotator(provider.apiKey).currentKey}"))
    return Request.Builder().url(url).apply { headers.forEach { (name, value) -> header(name, value) } }
}
