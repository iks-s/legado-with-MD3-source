package io.legado.app.domain.model.readaloud

/** Returns up to two punctuation-delimited lines beginning at the current spoken position. */
fun floatingReadAloudText(
    text: String,
    textOffset: Int = 0,
    nextText: String = "",
    maxSentences: Int = 2,
): String {
    if (text.isBlank() || maxSentences <= 0) return ""
    val current = text.drop(textOffset.coerceIn(0, text.length)).trim()
    val normalized = listOf(current, nextText.trim())
        .filter(String::isNotEmpty)
        .joinToString(" ")
        .replace(Regex("\\s+"), " ")
        .trim()
    if (normalized.isEmpty()) return ""

    val result = mutableListOf<String>()
    var start = 0
    var index = 0
    while (index < normalized.length && result.size < maxSentences) {
        if (normalized[index] in SENTENCE_ENDINGS) {
            var end = index + 1
            while (end < normalized.length && normalized[end] in CLOSING_MARKS) end++
            normalized.substring(start, end).trim().takeIf(String::isNotEmpty)?.let(result::add)
            start = end
            index = end - 1
        }
        index++
    }
    if (result.size < maxSentences && start < normalized.length) {
        normalized.substring(start).trim().takeIf(String::isNotEmpty)?.let(result::add)
    }
    return result.take(maxSentences).joinToString("\n")
}

private val SENTENCE_ENDINGS = setOf('。', '！', '？', '!', '?', '；', ';', '…')
private val CLOSING_MARKS = setOf('”', '’', '」', '』', '》', '）', ')', '】', ']', '}')
