package io.legado.app.feature.illustration

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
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
    val context = androidx.compose.ui.platform.LocalContext.current
    val viewModelScopeForRoute = rememberCoroutineScope()
    var exportingTaskKey by rememberSaveable { mutableStateOf<String?>(null) }
    val createDiagnosticsFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val key = exportingTaskKey
        exportingTaskKey = null
        if (uri != null && key != null) viewModel.onIntent(SceneMediaIntent.ExportTaskDiagnostics(key, uri))
    }
    val createConfigFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null && bookUrl != null) {
            viewModelScopeForRoute.launch {
                val bytes = viewModel.exportConfiguration(bookUrl)
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            }
        }
    }
    val importConfigFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes != null) viewModel.onIntent(SceneMediaIntent.ImportConfiguration(bytes))
        }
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
        onExportConfiguration = { createConfigFile.launch("legado-scene-config.zip") },
        onImportConfiguration = { importConfigFile.launch(arrayOf("application/zip", "application/octet-stream")) },
    )
}
