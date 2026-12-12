package io.legado.app.feature.reader.core.source

import io.legado.app.domain.model.AiCommentTarget

internal const val AI_COMMENT_BUBBLE_PREFIX = "legado-ai-comment:"

internal fun ReaderChapterSource.aiCommentTargets(bookUrl: String, bookName: String): List<AiCommentTarget> =
    paragraphs.mapNotNull { paragraph ->
        if (paragraph.start < 0 || paragraph.endExclusive <= paragraph.start ||
            paragraph.endExclusive > semanticContent.length) return@mapNotNull null
        val text = semanticContent.substring(paragraph.start, paragraph.endExclusive).trim()
        if (text.isBlank()) return@mapNotNull null
        AiCommentTarget(bookUrl, bookName, chapterIndex, paragraph.ordinal, paragraph.start, text)
    }

data class ReaderAiCommentBubble(
    val source: String,
    val chapterPosition: Int,
    val action: String,
)

internal fun ReaderChapterSource.withAiCommentBubbles(counts: Map<Int, Int>): ReaderChapterSource {
    val bubbles = buildMap {
        for (paragraph in paragraphs) {
            val count = counts[paragraph.ordinal]?.takeIf { it > 0 } ?: continue
            if (paragraph.start !in 0 until paragraph.endExclusive ||
                paragraph.endExclusive > minOf(characterCount, semanticContent.length)
            ) continue
            // Source spans include separators and sometimes trailing images/whitespace. The
            // bubble follows visible text, but its click and chapter anchors keep their old offsets.
            var textEnd = paragraph.endExclusive
            while (textEnd > paragraph.start && semanticContent[textEnd - 1].let {
                    it.isWhitespace() || it == '\uFFFC'
                }
            ) textEnd--
            if (textEnd == paragraph.start) continue
            put(textEnd, ReaderAiCommentBubble(
                // No count on the bubble: a single dot only says "this paragraph has discussion".
                // Blank text would make the renderer drop the bubble entirely.
                source = "bubble://paragraph?displayText=·",
                chapterPosition = paragraph.endExclusive,
                action = "$AI_COMMENT_BUBBLE_PREFIX$chapterIndex:${paragraph.start}",
            ))
        }
    }
    return if (bubbles == aiCommentBubbles) this else copy(aiCommentBubbles = bubbles)
}
