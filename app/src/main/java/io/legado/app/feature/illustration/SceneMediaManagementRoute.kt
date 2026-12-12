package io.legado.app.feature.illustration

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel

@Composable
fun SceneMediaManagementRoute(
    onBack: () -> Unit,
    bookUrl: String? = null,
    bookName: String? = null,
    chapterIndex: Int? = null,
    onOpenVideo: ((String) -> Unit)? = null,
    onOpenPromptChat: ((String) -> Unit)? = null,
    viewModel: SceneMediaViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel, bookUrl, bookName, chapterIndex) {
        viewModel.onIntent(SceneMediaIntent.Load(bookUrl, bookName, chapterIndex))
    }
    SceneMediaManagementScreen(
        state = state,
        onIntent = viewModel::onIntent,
        onBack = onBack,
        onOpenVideo = onOpenVideo,
        onOpenPromptChat = onOpenPromptChat,
    )
}
