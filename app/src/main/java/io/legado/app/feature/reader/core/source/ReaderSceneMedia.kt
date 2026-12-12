package io.legado.app.feature.reader.core.source

import io.legado.app.domain.model.SceneMediaPlacement
import io.legado.app.feature.reader.core.semantic.ReaderSemanticLocation

internal fun ReaderChapterSource.withSceneMedia(
    placement: SceneMediaPlacement,
    assets: List<Triple<String, String, String?>>,
    readPosition: Int = 0,
    paragraphStarts: Map<String, Int> = emptyMap(),
    paragraphTexts: Map<String, String> = emptyMap(),
    displayWidthFraction: Float = 1f,
    cornerRadiusPx: Float = 0f,
    fullPage: Boolean = false,
    /** Explicit, one-time anchors for results completed while this chapter was being read. */
    completedPositions: Map<String, Int> = emptyMap(),
): ReaderChapterSource {
    val sceneMedia = blocks.filterIsInstance<ReaderChapterSourceBlock.DecorationImage>()
        .filter { it.action?.startsWith(AI_COMMENT_BUBBLE_PREFIX) != true }
    val previousPositions = sceneMedia.associate { it.source to it.chapterPosition }
    val body = blocks.filterNot { it is ReaderChapterSourceBlock.DecorationImage &&
        it.action?.startsWith(AI_COMMENT_BUBBLE_PREFIX) != true }
    if (assets.isEmpty()) return if (body.size == blocks.size) this else copy(blocks = body)
    val firstBody = body.indexOfFirst { it !is ReaderChapterSourceBlock.Text || !it.isTitle }
        .takeIf { it >= 0 } ?: body.size
    val inserts = assets.mapNotNull { (quote, source, action) ->
        val selectedStart = paragraphStarts[source]
        val expectedText = paragraphTexts[source]
        val selected = selectedStart?.let { start -> paragraphs.firstOrNull { paragraph ->
            paragraph.start == start && run {
                val text = semanticContent.substring(paragraph.start, paragraph.endExclusive)
                if (expectedText != null) text.trim() == expectedText.trim() else quote in text
            }
        } }
        // A manual result belongs to its exact selected paragraph, even if already read.
        // If that paragraph changed, hide it instead of finding the same words elsewhere.
        if (selectedStart != null && selected == null) return@mapNotNull null
        val completedPosition = completedPositions[source]?.takeIf {
            ReaderSemanticLocation.isValidOffset(semanticContent, it)
        }
        // Completion anchors are immutable for a source in the coordinator. Prefer them
        // even if the repository revision briefly exposed this new asset before its callback.
        val position = selected?.endExclusive ?: completedPosition ?: previousPositions[source] ?: when (placement) {
            SceneMediaPlacement.START -> 0
            SceneMediaPlacement.END -> characterCount
            SceneMediaPlacement.SCENE -> {
                val match = paragraphs.firstOrNull {
                    val text = semanticContent.substring(it.start, it.endExclusive)
                    quote in text || quote in text.replace(Regex("<<[^<>]+>>"), "").replace(Regex("\\s+"), " ")
                }
                // Always follow the plot. Moving to the end past the current read position made
                // the image jump to the chapter tail whenever a chapter was re-opened.
                match?.endExclusive ?: characterCount
            }
        }
        val index = when {
            position == 0 -> firstBody
            position == characterCount -> body.size
            else -> (firstBody until body.size).firstOrNull { body[it].chapterPosition >= position } ?: body.size
        }
        index to ReaderChapterSourceBlock.DecorationImage(
            source = source,
            chapterPosition = position,
            action = action,
            displayWidthFraction = displayWidthFraction,
            cornerRadiusPx = cornerRadiusPx,
            fullPage = fullPage,
        )
    }.sortedBy { it.second.chapterPosition }.groupBy({ it.first }, { it.second })
    return copy(blocks = buildList {
        for (index in 0..body.size) {
            inserts[index]?.let(::addAll)
            body.getOrNull(index)?.let(::add)
        }
    })
}
