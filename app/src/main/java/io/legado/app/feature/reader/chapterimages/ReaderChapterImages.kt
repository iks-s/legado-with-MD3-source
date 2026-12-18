package io.legado.app.feature.reader.chapterimages

import io.legado.app.feature.reader.core.source.ReaderChapterInlineSource
import io.legado.app.feature.reader.core.source.ReaderChapterSource
import io.legado.app.feature.reader.core.source.ReaderChapterSourceBlock
import io.legado.app.feature.reader.platform.AndroidReaderHtmlSourceResolver
import io.legado.app.help.book.isParagraphBubbleImageSrc
import io.legado.app.model.ParagraphBubbleSource

/** Ordered, chapter-wide image projection; positions are stable UTF-16 chapter anchors. */
fun ReaderChapterSource.chapterImages(): List<ReaderChapterImage> = buildList {
    blocks.forEach { block ->
        when (block) {
            is ReaderChapterSourceBlock.Image -> add(
                ReaderChapterImage(block.source, block.chapterPosition, chapterIndex = chapterIndex, chapterTitle = title, semanticContent = semanticContent)
            )
            is ReaderChapterSourceBlock.DecorationImage -> add(
                ReaderChapterImage(block.source, block.chapterPosition, block.action, chapterIndex, title, semanticContent)
            )
            is ReaderChapterSourceBlock.Paragraph -> block.items
                .filterIsInstance<ReaderChapterInlineSource.Image>()
                .forEach { add(ReaderChapterImage(it.source, it.chapterPosition, it.action, chapterIndex, title, semanticContent)) }
            is ReaderChapterSourceBlock.Html -> {
                // Reuse the renderer's semantic parser: raw HTML offsets are not chapter anchors.
                AndroidReaderHtmlSourceResolver(baseTextSizePx = 16f, density = 1f)
                    .resolve(block.value, block.chapterPosition)
                    .flatMap { it.items }
                    .filterIsInstance<ReaderChapterInlineSource.Image>()
                    .forEach { add(ReaderChapterImage(it.source, it.chapterPosition, it.action, chapterIndex, title, semanticContent)) }
            }
            is ReaderChapterSourceBlock.Text,
            is ReaderChapterSourceBlock.PageBreak -> Unit
        }
    }
}.asSequence()
    .filter { it.source.isNotBlank() }
    .filterNot { image ->
        val source = image.source.trim()
        isParagraphBubbleImageSrc(source) ||
            ParagraphBubbleSource.isParagraphComment(source) ||
            image.action?.startsWith("legado-ai-comment:") == true
    }
    .groupBy { it.chapterIndex to it.source }
    .values
    .map { images -> images.minBy(ReaderChapterImage::chapterPosition) }
    .sortedWith(compareBy<ReaderChapterImage> { it.chapterIndex }.thenBy { it.chapterPosition })
