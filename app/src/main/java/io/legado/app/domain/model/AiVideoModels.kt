package io.legado.app.domain.model

/** Minimal text/keyframe video generation. Media URLs must be publicly accessible to the provider. */
data class AiVideoRequest(
    val model: AiModelConfig,
    val prompt: String,
    val seconds: Int = 5,
    val size: String = "720P",
    val aspectRatio: String = "16:9",
    val firstFrameUrl: String? = null,
    val lastFrameUrl: String? = null,
) {
    override fun toString() = "AiVideoRequest(model=${model.id}, seconds=$seconds)"
}

/** Bytes can be persisted by the caller without leaking platform file types into the contract. */
class AiVideoResult(val bytes: ByteArray, val mimeType: String = "video/mp4") {
    override fun toString() = "AiVideoResult(${bytes.size} bytes, $mimeType)"
}
