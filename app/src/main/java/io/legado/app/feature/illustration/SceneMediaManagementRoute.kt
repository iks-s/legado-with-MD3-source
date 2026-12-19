package io.legado.app.feature.illustration

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
    var exportingTaskKey by rememberSaveable { mutableStateOf<String?>(null) }
    val createDiagnosticsFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val key = exportingTaskKey
        exportingTaskKey = null
        if (uri != null && key != null) viewModel.onIntent(SceneMediaIntent.ExportTaskDiagnostics(key, uri))
    }
    LaunchedEffect(viewModel, bookUrl, bookName, chapterIndex) {
        viewModel.onIntent(SceneMediaIntent.Load(bookUrl, bookName, chapterIndex))
    }
    SceneMediaManagementScreen(
        state = state,
        onIntent = viewModel::onIntent,
        onBack = onBack,
        onOpenVideo = onOpenVideo,
        onOpenPromptChat = onOpenPromptChat,
        onExportDiagnostics = { key, fileName ->
            exportingTaskKey = key
            createDiagnosticsFile.launch(fileName)
        },
    )
}
