package io.legado.app.feature.reader.chapterimages

import androidx.compose.runtime.Stable

@Stable
data class ReaderChapterImage(
    val source: String,
    val chapterPosition: Int,
    val action: String? = null,
    val chapterIndex: Int = -1,
    val chapterTitle: String = "",
    val semanticContent: String = "",
)
