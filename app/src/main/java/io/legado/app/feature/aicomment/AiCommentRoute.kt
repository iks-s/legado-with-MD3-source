package io.legado.app.feature.aicomment

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.domain.model.AiCommentTarget
import org.koin.androidx.compose.koinViewModel

@Composable
fun AiCommentRoute(
    bookUrl: String,
    bookName: String,
    chapterIndex: Int,
    paragraphIndex: Int?,
    characterOffset: Int?,
    paragraphText: String,
    onBack: () -> Unit,
    chapterTargets: List<AiCommentTarget> = emptyList(),
    discussionOnly: Boolean = false,
    embedded: Boolean = false,
    closeStopsAuto: Boolean = false,
    onOpenSettings: (() -> Unit)? = null,
    viewModel: AiCommentViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(bookUrl, bookName, chapterIndex, paragraphIndex, characterOffset, paragraphText, chapterTargets) {
        viewModel.onIntent(AiCommentIntent.Load(AiCommentTarget(
            bookUrl = bookUrl,
            bookName = bookName,
            chapterIndex = chapterIndex,
            paragraphIndex = paragraphIndex,
            characterOffset = characterOffset,
            paragraphText = paragraphText,
        ), chapterTargets))
    }
    AiCommentScreen(
        state = state, onIntent = viewModel::onIntent, onBack = onBack,
        discussionOnly = discussionOnly, embedded = embedded, closeStopsAuto = closeStopsAuto,
        onOpenSettings = onOpenSettings,
    )
}
