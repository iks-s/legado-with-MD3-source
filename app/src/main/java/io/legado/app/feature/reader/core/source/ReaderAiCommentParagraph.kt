package io.legado.app.feature.reader.core.source

/** Shared semantic anchor for the selection and current-reading-position AI comment entries. */
data class ReaderAiCommentParagraph(val ordinal: Int?, val start: Int, val text: String)

fun readerAiCommentParagraph(source: ReaderChapterSource, position: Int): ReaderAiCommentParagraph? {
    val content = source.semanticContent
    if (content.isBlank()) return null
    val offset = position.coerceIn(0, content.lastIndex)
    val valid = source.paragraphs.filter { it.start >= 0 && it.endExclusive > it.start && it.endExclusive <= content.length }
    val paragraph = valid.firstOrNull { offset >= it.start && offset < it.endExclusive }
        ?: valid.firstOrNull { it.start >= offset }
        ?: valid.lastOrNull()
    if (paragraph != null) {
        val text = content.substring(paragraph.start, paragraph.endExclusive).trim()
        if (text.isNotBlank()) return ReaderAiCommentParagraph(paragraph.ordinal, paragraph.start, text)
    }
    val start = content.lastIndexOf('\n', (offset - 1).coerceAtLeast(-1)).let { it + 1 }
    val end = content.indexOf('\n', offset).takeIf { it >= 0 } ?: content.length
    val text = content.substring(start, end).trim()
    return text.takeIf { it.isNotBlank() }?.let { ReaderAiCommentParagraph(null, start, it) }
}
