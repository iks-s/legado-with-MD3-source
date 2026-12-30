package io.legado.app.data.repository.ai

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import io.legado.app.domain.gateway.AiImageGateway
import io.legado.app.domain.model.*
import io.legado.app.utils.GSON
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Native image transports. Retries transient failures without protocol fallback or generation redirects. */
class AiImageRepository(private val suppliedClient: OkHttpClient? = null) : AiImageGateway {
    private var waitBeforeRetry: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }

    internal constructor(
        suppliedClient: OkHttpClient?,
        waitBeforeRetry: suspend (Long) -> Unit,
    ) : this(suppliedClient) {
        this.waitBeforeRetry = waitBeforeRetry
    }

    private val client by lazy {
        (suppliedClient ?: OkHttpClient()).newBuilder().connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS).readTimeout(600, TimeUnit.SECONDS)
            .callTimeout(600, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
    }
    private val noRedirectClient by lazy { client.newBuilder().followRedirects(false).followSslRedirects(false).build() }

    override suspend fun generate(request: AiImageRequest): AiImageResult = withContext(Dispatchers.IO) {
        val keyRotator = KeyRotator(request.model.provider.apiKey, scope = "image")
        val generation = AiProviderRateLimiter.run(request.model.provider.baseUrl, "image") {
            retryImageRequest(waitBeforeRetry, keyRotator = keyRotator) {
                val keyedProvider = request.model.provider.copy(apiKey = keyRotator.currentKey)
                val keyedRequest = request.copy(model = request.model.copy(provider = keyedProvider))
                execute(imageWireRequest(keyedRequest), followRedirects = false, timeoutMillis = request.timeoutMillis)
            }
        }
        // Some compatible image endpoints return the encoded image directly instead of a JSON
        // envelope. Treat a valid image content type as a successful generation response.
        if (generation.mimeType?.substringBefore(';')?.startsWith("image/") == true || isImageBytes(generation.bytes)) {
            if (generation.bytes.isEmpty()) throw SceneMediaLocalException(SceneMediaIssue.IMAGE_EMPTY)
            return@withContext AiImageResult(
                generation.bytes,
                generation.statusCode,
                mimeType = generation.mimeType?.substringBefore(';') ?: "image/png",
            )
        }
        val root = parseSceneMediaJson(generation.bytes)
        val payload = decodeSceneMediaPayload {
            imagePayload(root, checkNotNull(AiImageModels.editProtocol(request.model.provider.protocol)))
        }
        val download = payload.url?.let { url ->
            val target = url.toHttpUrlOrNull()?.takeIf { it.isHttps }
                ?: throw SceneMediaLocalException(SceneMediaIssue.DOWNLOAD_URL)
            retryImageRequest(waitBeforeRetry, downloadOnly = true) {
                execute(Request.Builder().url(target).build(), timeoutMillis = request.timeoutMillis)
            }
        }
        val bytes = payload.base64?.let {
            if (it.length > MAX_RESPONSE_BYTES) throw SceneMediaLocalException(SceneMediaIssue.RESPONSE_TOO_LARGE)
            try {
                Base64.getDecoder().decode(it)
            } catch (_: IllegalArgumentException) {
                throw SceneMediaLocalException(SceneMediaIssue.IMAGE_BASE64)
            }
        } ?: download?.bytes ?: throw SceneMediaLocalException(SceneMediaIssue.IMAGE_MISSING)
        if (bytes.isEmpty()) throw SceneMediaLocalException(SceneMediaIssue.IMAGE_EMPTY)
        AiImageResult(bytes, generation.statusCode, download?.statusCode,
            payload.mimeType ?: download?.mimeType?.substringBefore(';'), returnedImageSeed(root))
    }

    private data class ImageHttpResponse(val bytes: ByteArray, val statusCode: Int, val mimeType: String?)

    private suspend fun execute(request: Request, followRedirects: Boolean = true, timeoutMillis: Long = 600_000L): ImageHttpResponse = suspendCancellableCoroutine { continuation ->
        val call = (if (followRedirects) client else noRedirectClient).newCall(request)
        // Request-specific timeout is controlled by the image generation setting; the shared client remains reusable.
        call.timeout().timeout(timeoutMillis.coerceIn(60_000L, 1_800_000L), TimeUnit.MILLISECONDS)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (continuation.isActive) continuation.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        if (!it.isSuccessful) throw it.sceneMediaHttpFailure()
                        if (it.body.contentLength() > MAX_RESPONSE_BYTES) throw SceneMediaLocalException(SceneMediaIssue.RESPONSE_TOO_LARGE)
                        val output = ByteArrayOutputStream()
                        it.body.byteStream().use { input ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                if (output.size() + n > MAX_RESPONSE_BYTES) throw SceneMediaLocalException(SceneMediaIssue.RESPONSE_TOO_LARGE)
                                output.write(buffer, 0, n)
                            }
                        }
                        ImageHttpResponse(output.toByteArray(), it.code, it.body.contentType()?.toString()?.take(128))
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (error: Exception) { if (continuation.isActive) continuation.resumeWithException(error) }
            }
        })
    }
}

private const val MAX_RESPONSE_BYTES = 48 * 1024 * 1024

private fun isImageBytes(bytes: ByteArray): Boolean {
    if (bytes.size < 8) return false
    return bytes.copyOfRange(0, 8).contentEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)) ||
        bytes.copyOfRange(0, 3).contentEquals(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte())) ||
        bytes.copyOfRange(0, 4).contentEquals(byteArrayOf(0x52, 0x49, 0x46, 0x46))
}


internal fun imageWireRequest(request: AiImageRequest): Request {
    val model = request.model
    val provider = model.provider
    val protocol = AiImageModels.editProtocol(provider.protocol)
        ?: throw SceneMediaLocalException(SceneMediaIssue.IMAGE_PROTOCOL)
    val capability = if (request.image == null) AiCapability.IMAGE_GENERATION else AiCapability.IMAGE_EDITING
    if (capability !in model.capabilities) throw SceneMediaLocalException(
        if (request.image == null && AiCapability.IMAGE_EDITING in model.capabilities) SceneMediaIssue.IMAGE_REFERENCE
        else SceneMediaIssue.IMAGE_CAPABILITY,
    )
    require(request.prompt.isNotBlank() && request.prompt.length <= 32_000) { "Invalid image prompt" }
    if (provider.baseUrl.isBlank() || provider.apiKey.split(',').none { it.isNotBlank() } || model.modelId.isBlank()) {
        throw SceneMediaLocalException(SceneMediaIssue.IMAGE_CONFIGURATION)
    }
    val supportsNegativePrompt = protocol in setOf(AiProtocol.DASHSCOPE_IMAGES, AiProtocol.SILICONFLOW_IMAGES)
    val negativePrompt = request.negativePrompt?.trim()?.takeIf(String::isNotBlank)
    val prompt = if (negativePrompt != null && !supportsNegativePrompt) {
        "${request.prompt}\nNegative prompt: $negativePrompt"
    } else request.prompt
    val data = request.image?.dataUrl
    val ratio = request.aspectRatio.takeIf { it in SUPPORTED_ASPECT_RATIOS }
    val explicitSize = validatedImageSize(model, request.imageSize, request.image != null)
    val size = explicitSize.ifEmpty { ratio?.let { openAiImageSize(model.modelId, it).orEmpty() }.orEmpty() }.takeIf(String::isNotEmpty)
    val textPart = mapOf("text" to prompt)
    val (path, body) = when (protocol) {
        AiProtocol.AGNES_IMAGES -> "/images/generations" to jsonBody(buildMap {
            put("model", model.modelId); put("prompt", prompt)
            put("size", "1K"); ratio?.let { put("ratio", it) }
            // Agnes currently documents no fixed-seed request parameter.
            if (data == null) put("return_base64", true)
            put("extra_body", buildMap<String, Any> {
                put("response_format", "b64_json")
                data?.let { put("image", listOf(it)) }
            })
        })
        AiProtocol.OPENAI_IMAGES -> if (request.image != null) {
            "/images/edits" to MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("model", model.modelId).addFormDataPart("prompt", prompt)
                .apply { size?.let { addFormDataPart("size", it) } }
                .addFormDataPart("image", "input.png", Base64.getDecoder().decode(request.image.base64Data)
                    .toRequestBody(request.image.mimeType.toMediaType())).build()
        } else "/images/generations" to jsonBody(buildMap {
            put("model", model.modelId); put("prompt", prompt); size?.let { put("size", it) }; put("n", 1)
        })
        AiProtocol.GEMINI_IMAGES -> "/interactions" to jsonBody(buildMap {
            put("model", model.modelId); put("store", false)
            put("input", buildList {
                add(mapOf("type" to "text", "text" to prompt))
                request.image?.let { add(mapOf("type" to "image", "mime_type" to it.mimeType, "data" to it.base64Data)) }
            })
            put("response_format", buildMap<String, Any> {
                    put("type", "image"); put("mime_type", "image/png")
                    ratio?.let { put("aspect_ratio", it) }
                })
        })
        AiProtocol.GEMINI_IMAGES_LEGACY -> {
            require(model.modelId.removePrefix("models/").matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid Gemini model ID" }
            "/models/${model.modelId.removePrefix("models/")}:generateContent" to jsonBody(buildMap {
                put("contents", listOf(mapOf("role" to "user", "parts" to buildList {
                    add(textPart)
                    request.image?.let { add(mapOf("inlineData" to mapOf("mimeType" to it.mimeType, "data" to it.base64Data))) }
                })))
                put("generationConfig", buildMap {
                    put("responseModalities", listOf("TEXT", "IMAGE"))
                    ratio?.let { put("imageConfig", mapOf("aspectRatio" to it)) }
                    request.seed?.let { put("seed", it) }
                })
            })
        }
        AiProtocol.SEEDREAM_IMAGES -> "/images/generations" to jsonBody(buildMap {
            put("model", model.modelId); put("prompt", prompt); if (explicitSize.isNotEmpty()) put("size", explicitSize) else ratio?.let { put("size", ratioToSeedreamSize(it)) }
            put("response_format", "b64_json"); put("stream", false); put("watermark", false)
            put("sequential_image_generation", "disabled")
            request.seed?.let { put("seed", it) }
            data?.let { put("image", it) }
        })
        AiProtocol.DASHSCOPE_IMAGES -> "/services/aigc/multimodal-generation/generation" to jsonBody(mapOf(
            "model" to model.modelId,
            "input" to mapOf("messages" to listOf(mapOf("role" to "user", "content" to buildList {
                data?.let { add(mapOf("image" to it)) }; add(textPart)
            }))), "parameters" to buildMap {
                negativePrompt?.let { put("negative_prompt", it) }
                put("n", 1); if (explicitSize.isNotEmpty()) put("size", explicitSize.replace('x', '*')) else ratio?.let { put("size", ratioToDashScopeSize(it)) }; put("prompt_extend", false)
                request.seed?.let { put("seed", it) }
            },
        ))
        AiProtocol.XAI_IMAGES -> (if (data == null) "/images/generations" else "/images/edits") to jsonBody(buildMap {
            put("model", model.modelId); put("prompt", prompt); put("n", 1); put("response_format", "b64_json"); ratio?.let { put("aspect_ratio", it) }
            data?.let { put("image", mapOf("url" to it, "type" to "image_url")) }
        })
        AiProtocol.SILICONFLOW_IMAGES -> "/images/generations" to jsonBody(buildMap {
            put("model", model.modelId); put("prompt", prompt)
            negativePrompt?.let { put("negative_prompt", it) }
            request.seed?.let { put("seed", it) }
            if (data == null) { if (explicitSize.isNotEmpty()) put("image_size", explicitSize) else ratio?.let { put("image_size", ratioToImageSize(it)) } } else put("image", data)
        })
        else -> error("Unsupported image protocol")
    }
    val endpoint = request.endpointPath?.takeIf { it.isNotBlank() } ?: path
    require(endpoint.startsWith('/') && !endpoint.startsWith("//") && !endpoint.contains('?') && !endpoint.contains('#') && !endpoint.contains("..")) { "Invalid image endpoint path" }
    val nativeHeaders = if (protocol == AiProtocol.GEMINI_IMAGES || protocol == AiProtocol.GEMINI_IMAGES_LEGACY)
        mapOf("x-goog-api-key" to KeyRotator(provider.apiKey).currentKey)
    else mapOf("Authorization" to "Bearer ${KeyRotator(provider.apiKey).currentKey}")
    return Request.Builder().url(provider.baseUrl.trimEnd('/') + endpoint).post(body).apply {
        provider.aiRequestHeaders(null, nativeHeaders).forEach { (name, value) -> header(name, value) }
    }.build()
}

private fun jsonBody(value: Any): RequestBody = GSON.toJson(value).toRequestBody("application/json".toMediaType())

private val SUPPORTED_ASPECT_RATIOS = setOf("1:1", "3:4", "4:3", "9:16", "16:9")
internal fun openAiImageSize(modelId: String, ratio: String?): String? = when {
    modelId.startsWith("dall-e-2") -> "1024x1024"
    modelId.startsWith("dall-e-3") -> when (ratio) {
        "3:4", "9:16" -> "1024x1792"
        "4:3", "16:9" -> "1792x1024"
        else -> "1024x1024"
    }
    modelId == "gpt-image-2" -> ratio?.let(::ratioToImageSize)
    modelId in setOf("gpt-image-1", "gpt-image-1-mini", "gpt-image-1.5", "chatgpt-image-latest") -> when (ratio) {
        "3:4", "9:16" -> "1024x1536"
        "4:3", "16:9" -> "1536x1024"
        else -> "1024x1024"
    }
    // Unknown compatible models retain their own default when no size was requested.
    else -> null
}

private fun ratioToSeedreamSize(ratio: String): String = when (ratio) {
    "3:4" -> "1728x2304"
    "4:3" -> "2304x1728"
    "9:16" -> "1440x2560"
    "16:9" -> "2560x1440"
    else -> "2048x2048"
}

private fun ratioToImageSize(ratio: String): String = when (ratio) {
    "3:4" -> "768x1024"
    "4:3" -> "1024x768"
    "9:16" -> "576x1024"
    "16:9" -> "1024x576"
    else -> "1024x1024"
}
private fun ratioToDashScopeSize(ratio: String): String = when (ratio) {
    "3:4" -> "928*1232"
    "4:3" -> "1232*928"
    "9:16" -> "720*1280"
    "16:9" -> "1280*720"
    else -> "1024*1024"
}

internal data class ImagePayload(val base64: String? = null, val url: String? = null, val mimeType: String? = null)

/** Only explicit response metadata is authoritative. Missing/invalid seeds stay unknown. */
internal fun returnedImageSeed(root: JsonObject): Long? {
    fun JsonObject.seed(): Long? = get("seed")?.takeIf { it.isJsonPrimitive }
        ?.asJsonPrimitive?.takeIf { it.isNumber || it.isString }?.asString
        ?.toLongOrNull()?.takeIf { it >= 0 }
    return root.objects("data").firstOrNull()?.seed()
        ?: root.objects("images").firstOrNull()?.seed()
        ?: root.get("parameters")?.takeIf { it.isJsonObject }?.asJsonObject?.seed()
        ?: root.get("output")?.takeIf { it.isJsonObject }?.asJsonObject?.seed()
        ?: root.seed()
}
private fun JsonObject.string(key: String): String? = get(key)?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
private fun JsonObject.objects(key: String): List<JsonObject> = getAsJsonArray(key)?.filter { it.isJsonObject }?.map(JsonElement::getAsJsonObject).orEmpty()

internal fun imagePayload(root: JsonObject, protocol: String): ImagePayload = when (protocol) {
    AiProtocol.GEMINI_IMAGES -> {
        if (root.string("status") !in setOf(null, "completed")) {
            throw SceneMediaLocalException(sceneMediaProviderIssue(root) ?: SceneMediaIssue.IMAGE_INCOMPLETE)
        }
        val image = root.objects("steps").filter { it.string("type") == "model_output" }
            .flatMap { it.objects("content") }.firstOrNull { it.string("type") == "image" }
            ?: throw SceneMediaLocalException(SceneMediaIssue.IMAGE_MISSING)
        if (image.string("mime_type") !in setOf("image/png", "image/jpeg", "image/webp")) {
            throw SceneMediaLocalException(SceneMediaIssue.IMAGE_FORMAT)
        }
        ImagePayload(base64 = image.string("data"), url = image.string("uri"), mimeType = image.string("mime_type"))
    }
    AiProtocol.GEMINI_IMAGES_LEGACY -> {
        val image = root.objects("candidates").flatMap { it.getAsJsonObject("content")?.objects("parts").orEmpty() }
            .filter { it.get("thought")?.asBoolean != true }.firstNotNullOfOrNull { it.getAsJsonObject("inlineData") ?: it.getAsJsonObject("inline_data") }
            ?: throw SceneMediaLocalException(SceneMediaIssue.IMAGE_MISSING)
        if ((image.string("mimeType") ?: image.string("mime_type")) !in setOf("image/png", "image/jpeg", "image/webp")) {
            throw SceneMediaLocalException(SceneMediaIssue.IMAGE_FORMAT)
        }
        ImagePayload(base64 = image.string("data"), mimeType = image.string("mimeType") ?: image.string("mime_type"))
    }
    AiProtocol.DASHSCOPE_IMAGES -> {
        val image = root.getAsJsonObject("output")?.objects("choices")?.flatMap { it.getAsJsonObject("message")?.objects("content").orEmpty() }
            ?.firstNotNullOfOrNull { it.string("image") }
            ?: throw SceneMediaLocalException(sceneMediaProviderIssue(root) ?: SceneMediaIssue.IMAGE_MISSING)
        if (image.startsWith("data:image/")) {
            val mime = image.substringAfter("data:").substringBefore(';').takeIf { it in setOf("image/png", "image/jpeg", "image/webp") }
                ?: throw SceneMediaLocalException(SceneMediaIssue.IMAGE_FORMAT)
            ImagePayload(base64 = image.substringAfter(";base64,"), mimeType = mime)
        } else ImagePayload(url = image)
    }
    AiProtocol.SILICONFLOW_IMAGES -> root.objects("images").firstOrNull()?.let { ImagePayload(url = it.string("url")) }
        ?: throw SceneMediaLocalException(sceneMediaProviderIssue(root) ?: SceneMediaIssue.IMAGE_MISSING)
    else -> root.objects("data").firstOrNull()?.let { ImagePayload(it.string("b64_json"), it.string("url")) }
        ?: throw SceneMediaLocalException(sceneMediaProviderIssue(root) ?: SceneMediaIssue.IMAGE_MISSING)
}
