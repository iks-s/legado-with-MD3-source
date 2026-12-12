package io.legado.app.data.repository

import kotlinx.serialization.Serializable

/** Offsets always refer to the full cleaned CURRENT chapter, never a concatenation of samples. */
@Serializable
internal data class SceneMediaChapterSegment(val start: Int, val text: String)

internal const val SCENE_CHAPTER_INPUT_CHARS = 20_000

/** One request, bounded source text: head/middle/tail of each placement region, including chapter end. */
internal fun sampleSceneMediaChapter(chapter: String, limit: Int): List<SceneMediaChapterSegment> {
    if (chapter.length <= SCENE_CHAPTER_INPUT_CHARS) return listOf(SceneMediaChapterSegment(0, chapter))
    val regions = limit.coerceIn(1, 3)
    val width = SCENE_CHAPTER_INPUT_CHARS / (regions * 3)
    return buildList {
        for (region in 0 until regions) {
            val begin = (chapter.length.toLong() * region / regions).toInt()
            val end = (chapter.length.toLong() * (region + 1) / regions).toInt()
            val starts = if (end - begin <= width) listOf(begin) else
                listOf(begin, begin + (end - begin - width) / 2, end - width)
            for (offset in starts.distinct()) {
                var start = offset
                var stop = minOf(offset + width, end)
                // Keep UTF-16 coordinates without sending lone halves of a supplementary character.
                if (start > 0 && chapter[start].isLowSurrogate() && chapter[start - 1].isHighSurrogate()) start++
                if (stop < chapter.length && stop > start && chapter[stop - 1].isHighSurrogate() && chapter[stop].isLowSurrogate()) stop--
                if (stop > start) add(SceneMediaChapterSegment(start, chapter.substring(start, stop)))
            }
        }
    }
}
