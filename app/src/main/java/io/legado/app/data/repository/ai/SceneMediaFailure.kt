package io.legado.app.data.repository.ai

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import io.legado.app.domain.model.AiHttpException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException

internal enum class SceneMediaIssue(val description: String) {
    INVALID_RESPONSE("服务响应格式无效"),
    SCENE_ANCHOR("未匹配到原文场景锚点"),
    SCENE_EMPTY("文本模型未返回可用的视觉场景，请调整文本模型或场景规则后重试"),
    SCENE_RESPONSE_FORMAT("场景分析 JSON 格式无效，请展开场景分析详情查看模型原始返回"),
    CHAPTER_EMPTY("章节正文为空或处理后无可用文字"),
    IMAGE_MODEL_UNAVAILABLE("所选图片模型不可用，请检查模型和服务是否启用"),
    IMAGE_PROTOCOL("所选服务协议不支持图片生成或编辑"),
    IMAGE_CAPABILITY("所选模型未启用所需的图片生成或编辑能力"),
    IMAGE_REFERENCE("所选模型需要图片编辑引用，请启用人物参考图并为本章人物配置可读取的本地头像，或选择支持文生图的模型"),
    IMAGE_CONFIGURATION("图片服务地址、密钥或模型 ID 未配置完整"),
    IMAGE_SIZE_INVALID("图片尺寸无效，请填写正整数宽×高或留空"),
    IMAGE_SIZE_UNSUPPORTED("所选协议、模型或编辑方式尚不支持该显式像素尺寸，请更换配置或清空尺寸"),
    IMAGE_DECODE("服务返回的图片无法解码"),
    RESPONSE_TOO_LARGE("服务响应超出大小限制"),
    IMAGE_INCOMPLETE("图片生成任务未完成"),
    IMAGE_MISSING("服务未返回图片（可能被内容策略拦截或仅返回了文本）"),
    IMAGE_FORMAT("服务返回了不支持的图片格式"),
    IMAGE_BASE64("服务返回了无效的图片编码"),
    IMAGE_EMPTY("服务返回了空图片"),
    DOWNLOAD_URL("服务未提供有效的 HTTPS 下载地址"),
    VIDEO_ID("服务未返回视频 ID"),
    VIDEO_EMPTY("服务返回了空视频"),
    VIDEO_FAILED("服务报告视频生成失败"),
    VIDEO_STATUS("服务返回了未知的视频任务状态"),
    VIDEO_POLL_LIMIT("已达到视频任务查询次数上限"),
    VIDEO_TIMEOUT("等待视频生成超时"),
    AUTHENTICATION("服务认证失败"),
    PERMISSION("服务拒绝访问"),
    QUOTA("服务额度不足"),
    RATE_LIMIT("请求过于频繁"),
    CONTENT_POLICY("请求被服务内容策略拦截"),
    INVALID_REQUEST("服务拒绝了请求参数"),
    MODEL_NOT_FOUND("服务找不到所选模型"),
}

internal class SceneMediaLocalException(val issue: SceneMediaIssue) : IllegalStateException(issue.description)

internal class SceneMediaHttpException(
    val statusCode: Int,
    val issue: SceneMediaIssue?,
    val retryAfterMillis: Long? = null,
    val providerDetail: String? = null,
) : IOException(httpDescription(statusCode, issue))

/** Use an app-defined stage label, never user or provider text. */
internal fun safeSceneMediaFailure(stage: String, error: Exception): String {
    if (error is CancellationException) throw error
    return "${stage}失败：${safeSceneMediaFailureDetail(error)}"
}

private fun safeSceneMediaFailureDetail(error: Exception): String = when (error) {
    is SceneMediaRetryExhaustedException -> {
        val cause = error.finalFailure.takeIf { it in SAFE_FAILURE_DETAILS || isSafeHttpFailureDetail(it) } ?: "网络通信失败"
        "自动重试结束（共尝试${error.attempts.coerceIn(2, MAX_IMAGE_RETRY_ATTEMPTS)}次），最后失败：$cause"
    }
    is SceneMediaLocalException -> error.issue.description
    is SceneMediaHttpException -> {
        val base = httpDescription(error.statusCode, error.issue)
        val detail = error.providerDetail?.replace(Regex("[\\r\\n]+"), " ")?.take(240)
        if (detail.isNullOrBlank()) base else "$base：服务返回 $detail"
    }
    is AiHttpException -> httpDescription(error.statusCode)
    is JsonParseException, is SerializationException -> SceneMediaIssue.INVALID_RESPONSE.description
    is InterruptedIOException, is TimeoutException -> "网络请求超时"
    is UnknownHostException -> "无法解析服务地址"
    is SSLException -> "无法建立安全连接"
    is ConnectException, is java.net.NoRouteToHostException -> "无法连接服务"
    is IOException -> "网络通信失败"
    is IllegalArgumentException -> "配置或请求参数无效"
    else -> "请检查正文或模型配置后手动重试"
}

private fun httpDescription(code: Int, issue: SceneMediaIssue? = null): String {
    val detail = issue?.description ?: when (code) {
        400, 422 -> SceneMediaIssue.INVALID_REQUEST.description
        401 -> SceneMediaIssue.AUTHENTICATION.description
        402 -> "服务要求付费或余额不足"
        403 -> SceneMediaIssue.PERMISSION.description
        404 -> "服务接口或资源不存在"
        408, 504 -> "服务请求超时"
        413 -> "请求内容过大"
        429 -> SceneMediaIssue.RATE_LIMIT.description
        in 500..599 -> "服务暂时不可用"
        else -> "服务返回非成功状态"
    }
    return "HTTP $code，$detail"
}

internal fun safeStoredSceneMediaFailure(value: String?): String? {
    value ?: return null
    val stages = listOf("检查生成配置", "读取正文", "分析场景", "生成图片", "保存图片", "校验图片", "生成视频", "保存视频", "生成视频预览图", "更新场景任务", "保存失败状态", "草拟画风提示")
    val prefix = stages.firstOrNull { value.startsWith("$it 失败：") || value.startsWith("${it}失败：") }
        ?: return value.takeIf { it in LEGACY_SAFE_FAILURES }
    val marker = if (value.startsWith("$prefix 失败：")) "$prefix 失败：" else "${prefix}失败："
    val detail = value.removePrefix(marker)
    return value.takeIf { isSafeStoredSceneMediaDetail(detail) }
}

private fun isSafeStoredSceneMediaDetail(detail: String): Boolean {
    if (detail in SAFE_FAILURE_DETAILS || detail in LEGACY_SAFE_FAILURES) return true
    val retry = Regex("^自动重试结束（共尝试([2-3])次），最后失败：(.+)$").matchEntire(detail)
        ?: return isSafeHttpFailureDetail(detail)
    val cause = retry.groupValues[2]
    return cause in SAFE_FAILURE_DETAILS || isSafeHttpFailureDetail(cause)
}

private fun isSafeHttpFailureDetail(detail: String): Boolean {
    val http = Regex("^HTTP ([0-9]{3})，(.+?)(?:：服务返回 .+)?$").matchEntire(detail) ?: return false
    val code = http.groupValues[1].toIntOrNull() ?: return false
    return detail == httpDescription(code) || SceneMediaIssue.entries.any { detail == httpDescription(code, it) }
}

private val SAFE_FAILURE_DETAILS = setOf(
    "网络请求超时", "无法解析服务地址", "无法建立安全连接", "无法连接服务", "网络通信失败",
    "配置或请求参数无效", "请检查正文或模型配置后手动重试", "存储空间不足，已暂停生成",
) + SceneMediaIssue.entries.map { it.description }

private val LEGACY_SAFE_FAILURES = setOf(
    "存储空间不足，已暂停生成", "上次生成中断，可能已计费", "图片生成失败：服务返回的图片格式无法解码",
    "任务记录无法读取，请在生成管理中核对", "未识别到可生成的场景，请检查章节内容后手动重试",
    "图片结果文件缺失或损坏，请手动重试任务",
)

private const val MAX_ERROR_BYTES = 8 * 1024L

internal fun Response.sceneMediaHttpFailure(): SceneMediaHttpException {
    // Error diagnostics are best-effort. Never replace a known HTTP status with a read failure.
    val rawDetail = if (body.contentLength() > MAX_ERROR_BYTES) null else try {
        peekBody(MAX_ERROR_BYTES + 1).string().trim().take(1200).takeIf { it.isNotBlank() }
    } catch (_: IOException) { null }
    val issue = if (body.contentLength() > MAX_ERROR_BYTES) null else try {
        val bytes = peekBody(MAX_ERROR_BYTES + 1).bytes()
        if (bytes.size > MAX_ERROR_BYTES) null else sceneMediaProviderIssue(parseSceneMediaJson(bytes))
    } catch (_: IOException) {
        null
    } catch (_: SceneMediaLocalException) {
        null
    }
    return SceneMediaHttpException(code, issue, boundedRetryAfterMillis(header("Retry-After")), rawDetail)
}

private fun boundedRetryAfterMillis(value: String?): Long? = value?.trim()?.toLongOrNull()
    ?.takeIf { it >= 0L }
    ?.coerceAtMost(MAX_IMAGE_RETRY_AFTER_SECONDS)
    ?.times(1_000L)

private const val MAX_IMAGE_RETRY_AFTER_SECONDS = 120L

internal fun parseSceneMediaJson(bytes: ByteArray): JsonObject = decodeSceneMediaPayload {
    JsonParser.parseString(extractJsonObject(bytes.toString(Charsets.UTF_8))).asJsonObject
}

private fun extractJsonObject(text: String): String {
    var start = -1
    var depth = 0
    var quoted = false
    var escaped = false
    for (index in text.indices) {
        val char = text[index]
        if (quoted) {
            if (escaped) escaped = false
            else if (char == '\\') escaped = true
            else if (char == '"') quoted = false
            continue
        }
        if (char == '"') quoted = true
        else if (char == '{') {
            if (depth == 0) start = index
            depth++
        } else if (char == '}' && depth > 0) {
            depth--
            if (depth == 0 && start >= 0) return text.substring(start, index + 1)
        }
    }
    throw JsonParseException("No complete JSON object")
}

internal inline fun <T> decodeSceneMediaPayload(decode: () -> T): T = try {
    decode()
} catch (error: SceneMediaLocalException) {
    throw error
} catch (_: JsonParseException) {
    throw SceneMediaLocalException(SceneMediaIssue.INVALID_RESPONSE)
} catch (_: IllegalStateException) {
    throw SceneMediaLocalException(SceneMediaIssue.INVALID_RESPONSE)
} catch (_: ClassCastException) {
    throw SceneMediaLocalException(SceneMediaIssue.INVALID_RESPONSE)
} catch (_: UnsupportedOperationException) {
    throw SceneMediaLocalException(SceneMediaIssue.INVALID_RESPONSE)
}

internal fun sceneMediaProviderIssue(root: JsonObject): SceneMediaIssue? {
    val error = root.get("error")?.takeIf { it.isJsonObject }?.asJsonObject
    return sequenceOf(error?.get("code"), root.get("code"), error?.get("status"))
        .firstNotNullOfOrNull { field ->
            val value = field?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            when (value) {
                "invalid_api_key", "InvalidApiKey", "UNAUTHENTICATED" -> SceneMediaIssue.AUTHENTICATION
                "permission_denied", "AccessDenied", "PERMISSION_DENIED" -> SceneMediaIssue.PERMISSION
                "insufficient_quota", "quota_exceeded", "Arrearage" -> SceneMediaIssue.QUOTA
                "rate_limit_exceeded", "Throttling", "RESOURCE_EXHAUSTED" -> SceneMediaIssue.RATE_LIMIT
                "content_policy_violation", "data_inspection_failed", "InputImageSensitiveContentDetected", "OutputImageSensitiveContentDetected" -> SceneMediaIssue.CONTENT_POLICY
                "invalid_request_error", "InvalidParameter", "INVALID_ARGUMENT" -> SceneMediaIssue.INVALID_REQUEST
                "model_not_found", "ModelNotFound" -> SceneMediaIssue.MODEL_NOT_FOUND
                else -> null
            }
        }
}
