package io.legado.app.feature.reader.chapterimages

/** Returns a compact source excerpt around an image's UTF-16 chapter anchor. */
fun chapterImageExcerpt(text: String, position: Int, radius: Int = 110): String {
    if (text.isBlank()) return ""
    val start = (position - radius).coerceIn(0, text.length)
    val end = (position + radius).coerceIn(start, text.length)
    return text.substring(start, end)
        .replace(Regex("(?i)\\[?object(?:\\s+Object)?\\]?|\\bobj\\b\\s*[:=]?"), " ")
        .replace(Regex("[\\u0000-\\u001f\\u007f\\ufffc\\ufffd]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .takeIf(String::isNotBlank).orEmpty()
}
