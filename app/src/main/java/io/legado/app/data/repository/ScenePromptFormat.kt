package io.legado.app.data.repository

import io.legado.app.domain.model.SceneMediaPromptFormat

internal fun formatPromptText(value: String, format: SceneMediaPromptFormat): String {
    val trimmed = value.trim()
    if (format == SceneMediaPromptFormat.NATURAL_LANGUAGE) return trimmed
    return trimmed
        .split(Regex("[,;\\n]"))
        .map(String::trim)
        .filter(String::isNotBlank)
        .joinToString(", ")
}
