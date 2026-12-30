package io.legado.app.data.repository

import io.legado.app.domain.model.SceneMediaPromptFormat

internal data class CompiledScenePrompt(
    val positive: String,
    val negative: String,
    val appliedCustomInstructions: List<String>,
)

internal data class BoundedSceneImagePrompt(val positive: String, val negative: String)

/** Keep combined positive/negative text below common image-provider prompt limits. */
internal fun boundSceneImagePrompt(
    positive: String,
    negative: String,
    maxTotalChars: Int = 9_000,
    maxPositiveChars: Int = 7_600,
    maxNegativeChars: Int = 1_300,
): BoundedSceneImagePrompt {
    require(maxTotalChars > 0 && maxPositiveChars > 0 && maxNegativeChars > 0)
    val positiveLimit = minOf(maxPositiveChars, maxTotalChars - minOf(maxNegativeChars, 500))
    val boundedPositive = trimPromptAtBoundary(positive.trim(), positiveLimit)
    val negativeLimit = minOf(maxNegativeChars, maxTotalChars - boundedPositive.length)
    val boundedNegative = compactNegativePrompt(negative, negativeLimit)
    return BoundedSceneImagePrompt(boundedPositive, boundedNegative)
}

private fun trimPromptAtBoundary(value: String, limit: Int): String {
    if (value.length <= limit) return value
    val prefix = value.take(limit)
    val boundary = maxOf(prefix.lastIndexOf('\n'), prefix.lastIndexOf('。'), prefix.lastIndexOf('；'))
    return (if (boundary >= limit * 3 / 4) prefix.take(boundary) else prefix).trimEnd()
}

private fun compactNegativePrompt(value: String, limit: Int): String {
    if (limit <= 0 || value.isBlank()) return ""
    val items = value.split(Regex("[,，;；、\\n]+"))
        .map(String::trim)
        .filter(String::isNotBlank)
        .distinctBy { it.lowercase() }
    val result = StringBuilder()
    for (item in items) {
        val separator = if (result.isEmpty()) "" else "、"
        if (result.length + separator.length + item.length > limit) break
        result.append(separator).append(item)
    }
    return result.toString().ifBlank { value.take(limit).trimEnd() }
}

/** The only place where the final image prompt's semantic layers are ordered. */
internal object ScenePromptCompiler {
    fun compile(
        format: SceneMediaPromptFormat,
        scene: String,
        worldStyle: String,
        identity: List<String>,
        continuity: List<String>,
        objects: List<String>,
        positiveBase: String,
        characterPrompt: String,
        style: String,
        presetRules: List<String>,
        negativeBase: String,
        contentGuard: String,
        negativeRules: List<String>,
    ): CompiledScenePrompt {
        val positiveParts = buildList {
            positiveBase.takeIf(String::isNotBlank)?.let(::add)
            add(scene)
            worldStyle.takeIf(String::isNotBlank)?.let { add("Book-wide art direction: $it") }
            identity.filter(String::isNotBlank).takeIf { it.isNotEmpty() }?.let { add(it.joinToString("\n")) }
            continuity.filter(String::isNotBlank).takeIf { it.isNotEmpty() }?.let { add(it.joinToString("\n")) }
            objects.filter(String::isNotBlank).takeIf { it.isNotEmpty() }?.let { add(it.joinToString("\n")) }
            characterPrompt.takeIf(String::isNotBlank)?.let { add("User character instruction: $it") }
            presetRules.filter(String::isNotBlank).forEach(::add)
            style.takeIf(String::isNotBlank)?.let { add(it) }
        }
        val negativeParts = buildList {
            negativeBase.takeIf(String::isNotBlank)?.let(::add)
            contentGuard.takeIf(String::isNotBlank)?.let(::add)
            negativeRules.filter(String::isNotBlank).forEach(::add)
        }
        val applied = buildList {
            if (positiveBase.isNotBlank()) add("positivePrompt")
            if (characterPrompt.isNotBlank()) add("characterPrompt")
            if (style.isNotBlank()) add("style")
            if (presetRules.isNotEmpty()) add("presets")
            if (negativeBase.isNotBlank()) add("negativePrompt")
            if (contentGuard.isNotBlank()) add("contentGuard")
        }
        return CompiledScenePrompt(
            positive = positiveParts.joinToString("\n").let { if (format == SceneMediaPromptFormat.TAGS) it.replace("\n", ", ") else it },
            negative = negativeParts.joinToString(", "),
            appliedCustomInstructions = applied,
        )
    }
}
