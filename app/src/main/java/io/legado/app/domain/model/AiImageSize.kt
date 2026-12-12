package io.legado.app.domain.model

/** Blank means unspecified; null means invalid. Never coerce an invalid explicit size to blank. */
internal fun normalizeImageSize(value: String): String? {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return ""
    val match = Regex("([0-9]+)\\s*[xX×]\\s*([0-9]+)").matchEntire(trimmed) ?: return null
    val width = match.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
    val height = match.groupValues[2].toIntOrNull()?.takeIf { it > 0 } ?: return null
    return "${width}x$height"
}
