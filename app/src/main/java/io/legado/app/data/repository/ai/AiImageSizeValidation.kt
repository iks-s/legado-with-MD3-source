package io.legado.app.data.repository.ai

import io.legado.app.domain.model.AiImageModels
import io.legado.app.domain.model.AiModelConfig
import io.legado.app.domain.model.AiProtocol
import io.legado.app.domain.model.normalizeImageSize

/** Shared by scene preflight and the transport; never sends a probe or changes a rejected size. */
internal fun validatedImageSize(model: AiModelConfig, value: String, editing: Boolean): String {
    val size = normalizeImageSize(value)
        ?: throw SceneMediaLocalException(SceneMediaIssue.IMAGE_SIZE_INVALID)
    if (size.isEmpty()) return size
    val supported = when (AiImageModels.editProtocol(model.provider.protocol)) {
        AiProtocol.OPENAI_IMAGES -> {
            val id = model.modelId.lowercase()
            when {
                id.startsWith("dall-e-2") -> size in setOf("256x256", "512x512", "1024x1024")
                id.startsWith("dall-e-3") -> !editing && size in setOf("1024x1024", "1024x1792", "1792x1024")
                // These fixed-size GPT Image models do not accept arbitrary pixel dimensions.
                id in setOf("gpt-image-1", "gpt-image-1-mini", "gpt-image-1.5", "chatgpt-image-latest") ->
                    size in setOf("1024x1024", "1024x1536", "1536x1024")
                else -> true // User-configurable OpenAI-compatible models receive the explicit value.
            }
        }
        AiProtocol.SEEDREAM_IMAGES, AiProtocol.DASHSCOPE_IMAGES -> true
        AiProtocol.SILICONFLOW_IMAGES -> !editing
        // Ratio/resolution-tier support is not evidence of arbitrary pixel-size support.
        else -> false
    }
    if (!supported) throw SceneMediaLocalException(SceneMediaIssue.IMAGE_SIZE_UNSUPPORTED)
    return size
}
