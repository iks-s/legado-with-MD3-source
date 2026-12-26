package io.legado.app.feature.illustration

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.legado.app.R
import io.legado.app.domain.model.SceneMediaKind
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.adaptiveHorizontalPadding
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.button.SecondaryButton
import io.legado.app.ui.widget.components.card.NormalCard
import io.legado.app.ui.widget.components.tabRow.CardTabRow
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import io.legado.app.ui.widget.components.topbar.TopBarNavigationButton
import io.legado.app.ui.widget.components.topbar.TopBarActionButton
import kotlinx.collections.immutable.persistentListOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SceneMediaManagementScreen(
    state: SceneMediaUiState,
    onIntent: (SceneMediaIntent) -> Unit,
    onBack: () -> Unit,
    onOpenVideo: ((String) -> Unit)? = null,
    onOpenPromptChat: ((String) -> Unit)? = null,
    onExportDiagnostics: (String, String) -> Unit,
    onExportConfiguration: () -> Unit = {},
    onImportConfiguration: () -> Unit = {},
) {
    var showResults by rememberSaveable { mutableStateOf(false) }
    val settingsList = rememberLazyListState()
    val resultsList = rememberLazyListState()
    val scrollBehavior = GlassTopAppBarDefaults.defaultScrollBehavior()
    AppScaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            GlassMediumFlexibleTopAppBar(
                title = stringResource(R.string.scene_media_title),
                scrollBehavior = scrollBehavior,
                navigationIcon = { TopBarNavigationButton(onClick = onBack) },
                actions = {
                    TopBarActionButton(
                        onClick = onImportConfiguration,
                        imageVector = androidx.compose.material.icons.Icons.Default.FileUpload,
                        contentDescription = "导入生图配置",
                    )
                    TopBarActionButton(
                        onClick = onExportConfiguration,
                        imageVector = androidx.compose.material.icons.Icons.Default.FileDownload,
                        contentDescription = "导出生图配置",
                    )
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().adaptiveHorizontalPadding()) {
                CardTabRow(
                    tabTitles = persistentListOf(
                        stringResource(R.string.setting),
                        stringResource(R.string.scene_media_all_results),
                    ),
                    selectedTabIndex = if (showResults) 1 else 0,
                    onTabSelected = { showResults = it == 1 },
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (showResults) {
                    SceneMediaHistory(state, resultsList, onIntent, onOpenVideo, onExportDiagnostics)
                } else {
                    LazyColumn(
                        state = settingsList,
                        contentPadding = PaddingValues(top = 8.dp, bottom = 120.dp),
                    ) {
                        item(key = "prompt-chat") {
                            io.legado.app.ui.widget.components.button.series.MediumTonalButton(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                icon = androidx.compose.material.icons.Icons.Default.AutoAwesome,
                                enabled = onOpenPromptChat != null,
                                text = stringResource(R.string.scene_media_open_prompt_chat),
                                onClick = {
                                    onOpenPromptChat?.invoke(buildScenePromptContext(state))
                                },
                            )
                        }
                        item(key = "settings") { SceneMediaSettingsContent(state, onIntent) }
                    }
                }
            }
        }
    }
}

internal fun buildScenePromptContext(state: SceneMediaUiState): String = buildString {
    appendLine("Book URL: ${state.currentBookUrl.orEmpty()}")
    appendLine("Current chapter (zero-based): ${state.currentChapterIndex}")
    appendLine("Read get_scene_prompt_settings for current values and ids before editing. Show proposed changes and removals; apply them only after user confirmation. Missing fields keep existing values, empty strings clear text, and null restores book inheritance or a visual profile AI draft. Use deletePresetIds for full preset removal.")
    appendLine("SCENE IMAGE PROMPTS: all saved generated scene prompts")
    state.tasks.flatMap { it.prompts }.forEachIndexed { index, prompt ->
        appendLine("[Generated prompt $index]")
        appendLine(prompt)
    }
    state.tasks.flatMap { it.assets }.map { it.prompt }.filter(String::isNotBlank).forEachIndexed { index, prompt ->
        appendLine("[Asset prompt $index]")
        appendLine(prompt)
    }
    state.worldStyle?.let {
        appendLine("[World-book visual style]")
        appendLine(it.visualStyle)
        appendLine("Summary: ${it.summary}")
    }
    state.characterReferences.forEach { reference ->
        appendLine("[Saved anime character reference: ${reference.name}, id=${reference.id}]")
        if (reference.animePrototype.isNotBlank()) appendLine("Anime prototype: ${reference.animePrototype}")
        if (reference.appearance.isNotBlank()) appendLine("Appearance: ${reference.appearance}")
        if (reference.clothing.isNotBlank()) appendLine("Clothing: ${reference.clothing}")
        if (reference.avatarUri != null) appendLine("Reference image: ${reference.avatarUri}")
    }
    state.visualProfiles.forEach { profile ->
        appendLine("[Character visual profile: ${profile.name}, id=${profile.id}]")
        appendLine(profile.prompt)
        if (profile.assumptions.isNotBlank()) appendLine("Assumptions: ${profile.assumptions}")
        profile.timeline.forEach { entry ->
            appendLine("Timeline chapter ${entry.chapter + 1}: ${entry.summary}")
            if (entry.stateChanges.isNotBlank()) appendLine("State changes: ${entry.stateChanges}")
            if (entry.evidence.isNotBlank()) appendLine("Evidence: ${entry.evidence}")
        }
    }
    appendLine("[Scene settings]")
    appendLine("Preset: ${state.settings.preset}")
    appendLine("Global style: ${state.settings.style}")
    appendLine("Positive prompt: ${state.settings.positivePrompt}")
    val book = state.currentBookUrl?.let(state.settings.bookSettings::get)
    appendLine("Book style override (null inherits): ${book?.style}")
    appendLine("Book character rule override (null inherits): ${book?.characterPrompt}")
    appendLine("Use character profiles: ${book?.useCharacterProfiles ?: state.settings.useCharacterProfiles}")
    appendLine("Use reference images: ${book?.useCharacterReferences ?: state.settings.useCharacterReferences}")
    appendLine("Auto-discover visual profiles: ${book?.autoVisualProfiles ?: state.settings.autoVisualProfiles}")
    appendLine("Negative prompt: ${state.settings.negativePrompt}")
    appendLine("Content guard: ${state.settings.contentGuard}")
    appendLine("Character prompt: ${state.settings.characterPrompt}")
    state.settings.presets.forEach { preset ->
        appendLine("[Scene preset ${preset.name}, id=${preset.id}, category=${preset.category}, enabled=${preset.enabled}]")
        appendLine(preset.text)
    }
}

@Composable
private fun SceneMediaHistory(
    state: SceneMediaUiState,
    listState: LazyListState,
    onIntent: (SceneMediaIntent) -> Unit,
    onOpenVideo: ((String) -> Unit)?,
    onExportDiagnostics: (String, String) -> Unit,
) {
    var deleteKey by rememberSaveable { mutableStateOf<String?>(null) }
    var retryKey by rememberSaveable { mutableStateOf<String?>(null) }
    var clearFinished by rememberSaveable { mutableStateOf(false) }
    val taskGroups = remember(state.tasks) {
        state.tasks.groupBy { task ->
            if (task.bookUrl.isNotBlank() && task.chapterIndex >= 0) Triple(task.bookUrl, task.chapterIndex, "")
            else Triple("", -1, task.key)
        }.values.toList()
    }
    val hasFinished = state.tasks.any { it.complete && !it.inFlight }
    val retryTask = state.tasks.firstOrNull { it.key == retryKey }
    val canRetry: (SceneMediaTaskUi) -> Boolean = { task ->
        !state.busy && !task.complete && task.retryable && task.error != null && task.chapterIndex >= 0 &&
            task.bookUrl == state.currentBookUrl
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "prompt-actions") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    text = stringResource(if (state.translatingPrompts) R.string.scene_media_prompt_translation_loading else R.string.scene_media_translate_prompts),
                    enabled = state.canTranslatePrompts,
                    onClick = { onIntent(SceneMediaIntent.TranslatePrompts) },
                )
                state.message?.let { AppText(it) }
            }
        }
        if (state.tasks.isEmpty()) {
            item(key = "empty") { AppText(stringResource(R.string.scene_media_no_results)) }
        } else {
            item(key = "actions") {
                SecondaryButton(
                    text = stringResource(R.string.scene_media_clear_finished),
                    enabled = hasFinished,
                    onClick = { clearFinished = true },
                )
            }
            items(taskGroups, key = { it.first().key }, contentType = { "chapter" }) { versions ->
                val latest = versions.first()
                var expanded by rememberSaveable(latest.key) { mutableStateOf(false) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (if (expanded) versions else listOf(latest)).forEach { task ->
                        key(task.key) {
                            SceneMediaTaskCard(
                                task = task,
            state = state,
                                onIntent = onIntent,
                                onRetry = if (canRetry(task)) ({ retryKey = task.key }) else null,
                                onDelete = if (!task.inFlight) ({ deleteKey = task.key }) else null,
                                onOpenVideo = onOpenVideo,
                                onExportDiagnostics = onExportDiagnostics,
                            )
                        }
                    }
                    if (versions.size > 1) {
                        val historyLabel = if (expanded) stringResource(R.string.scene_media_hide_chapter_versions)
                            else stringResource(R.string.scene_media_show_chapter_versions, versions.size - 1)
                        SecondaryButton(text = historyLabel, onClick = { expanded = !expanded })
                    }
                }
            }
        }
    }

    val pendingDelete = deleteKey
    if (pendingDelete != null) {
        SceneMediaHistoryConfirmation(
            title = stringResource(R.string.scene_media_delete),
            text = stringResource(R.string.scene_media_delete_confirm),
            enabled = state.tasks.any { it.key == pendingDelete && !it.inFlight },
            onDismiss = { deleteKey = null },
            onConfirm = { onIntent(SceneMediaIntent.DeleteTask(pendingDelete)) },
        )
    }
    if (clearFinished) {
        SceneMediaHistoryConfirmation(
            title = stringResource(R.string.scene_media_clear_finished),
            text = stringResource(R.string.scene_media_delete_all_confirm),
            enabled = hasFinished,
            onDismiss = { clearFinished = false },
            onConfirm = { onIntent(SceneMediaIntent.ClearFinishedTasks) },
        )
    }
    if (retryKey != null) {
        SceneMediaHistoryConfirmation(
            title = stringResource(R.string.scene_media_retry_chapter),
            text = stringResource(R.string.scene_media_retry_desc),
            enabled = retryTask != null && canRetry(retryTask),
            onDismiss = { retryKey = null },
            onConfirm = {
                if (retryTask != null) onIntent(SceneMediaIntent.RetryTask(retryTask.key))
            },
        )
    }
}

@Composable
private fun SceneMediaHistoryConfirmation(
    title: String,
    text: String,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppAlertDialog(
        show = true,
        title = title,
        text = text,
        confirmText = title,
        confirmEnabled = enabled,
        onConfirm = {
            onDismiss()
            if (enabled) onConfirm()
        },
        dismissText = stringResource(R.string.cancel),
        onDismiss = onDismiss,
        onDismissRequest = onDismiss,
    )
}

@Composable
private fun SceneMediaTaskCard(
    task: SceneMediaTaskUi,
    state: SceneMediaUiState,
    onIntent: (SceneMediaIntent) -> Unit,
    onRetry: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onOpenVideo: ((String) -> Unit)?,
    onExportDiagnostics: (String, String) -> Unit,
) {
    var avatarAsset by remember { mutableStateOf<SceneMediaAssetUi?>(null) }
    val clipboard = LocalClipboardManager.current
    NormalCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val chapter = when {
                task.chapterTitle.isNotBlank() -> task.chapterTitle
                task.chapterIndex >= 0 -> stringResource(R.string.chapter_index_format, task.chapterIndex + 1)
                else -> stringResource(R.string.scene_media_legacy_result)
            }
            AppText(
                text = chapter,
                style = LegadoTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            if (task.bookName.isNotBlank()) AppText(task.bookName)
            val status = when {
                task.inFlight && state.busy -> R.string.scene_media_working
                task.inFlight -> R.string.scene_media_task_interrupted
                task.complete -> R.string.scene_media_task_complete
                task.error != null -> R.string.scene_media_task_failed
                else -> R.string.scene_media_task_interrupted
            }
            if (task.stage.isNotBlank() || task.startedAt > 0L) {
                val elapsed = if (task.startedAt > 0L) {
                    val end = task.finishedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
                    (end - task.startedAt).coerceAtLeast(0L) / 1000L
                } else 0L
                AppText("${task.stage.ifBlank { "处理中" }} · ${elapsed / 60}:${(elapsed % 60).toString().padStart(2, '0')}", style = LegadoTheme.typography.bodySmall, color = LegadoTheme.colorScheme.onSurfaceVariant)
            }
            AppText(
                text = stringResource(status),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = if (status == R.string.scene_media_task_failed) LegadoTheme.colorScheme.error
                    else LegadoTheme.colorScheme.onSurfaceVariant,
            )
            task.error?.let { failure ->
                AppText(failure, color = LegadoTheme.colorScheme.error)
            }
            SecondaryButton(
                text = stringResource(
                    if (state.diagnosticsSavingKey == task.key) R.string.scene_media_diagnostics_saving
                    else R.string.scene_media_diagnostics_export,
                ),
                enabled = state.diagnosticsSavingKey != task.key,
                onClick = {
                    val chapter = if (task.chapterIndex >= 0) "chapter-${task.chapterIndex + 1}" else "task"
                    onExportDiagnostics(task.key, "legado-scene-$chapter-${task.key.take(8)}.txt")
                },
            )
            if (state.diagnosticsSavedKey == task.key) {
                AppText(stringResource(R.string.scene_media_diagnostics_saved), color = LegadoTheme.colorScheme.primary)
            }
            state.diagnosticsExportError?.let { error ->
                AppText(error, color = LegadoTheme.colorScheme.error)
            }
            task.assets.forEach { asset ->
                key(asset.id) {
                    SceneMediaPreview(asset, onOpenVideo, onLongPress = { avatarAsset = asset })
                    AppText(
                        if (asset.seed == null) stringResource(R.string.scene_media_seed_not_returned)
                        else stringResource(R.string.scene_media_seed_returned, asset.seed.toString()),
                        style = LegadoTheme.typography.bodySmall,
                    )
                    asset.seed?.let { seed ->
                        SecondaryButton(
                            text = stringResource(R.string.scene_media_seed_use_returned),
                            onClick = { onIntent(SceneMediaIntent.ImageSeed(seed)) },
                        )
                    }
                    if (asset.negativePrompt.isNotBlank()) {
                        AppText(stringResource(R.string.scene_media_asset_negative_prompt), style = LegadoTheme.typography.titleSmall)
                        AppText(asset.negativePrompt)
                    }
                    SceneMediaPromptField(
                        state, stringResource(R.string.scene_media_asset_prompt), asset.prompt, onIntent,
                        editEnabled = !task.inFlight,
                        description = stringResource(R.string.scene_media_saved_prompt_edit_desc),
                        onSave = { onIntent(SceneMediaIntent.EditSavedPrompt(task.key, it, assetId = asset.id)) },
                    )
                }
            }
            avatarAsset?.let { asset ->
                AppAlertDialog(
                    show = true,
                    title = "设置为人物头像",
                    text = "选择要使用这张图片的人物档案",
                    confirmText = "关闭",
                    onConfirm = { avatarAsset = null },
                    onDismissRequest = { avatarAsset = null },
                    content = {
                        state.characterReferences.forEach { character ->
                            SecondaryButton(
                                text = character.name,
                                onClick = {
                                    asset.previewUri?.let { onIntent(SceneMediaIntent.SetImageAsAvatar(character.id, it)) }
                                    avatarAsset = null
                                },
                            )
                        }
                    },
                )
            }
            if (task.analysisRequest.isNotBlank() || task.analysisReasoning.isNotBlank() || task.analysisResponse.isNotBlank() ||
                task.imageRequest.isNotBlank() || task.imageResponse.isNotBlank()
            ) {
                var diagnosticsExpanded by rememberSaveable(task.key) { mutableStateOf(false) }
                SecondaryButton(
                    text = stringResource(if (diagnosticsExpanded) R.string.scene_media_analysis_hide else R.string.scene_media_analysis_show),
                    onClick = { diagnosticsExpanded = !diagnosticsExpanded },
                )
                if (diagnosticsExpanded) {
                    if (task.analysisRequest.isNotBlank()) {
                        AppText(stringResource(R.string.scene_media_analysis_request), style = LegadoTheme.typography.titleSmall)
                         SceneMediaCopyableText(task.analysisRequest, clipboard)
                    }
                    if (task.analysisReasoning.isNotBlank()) {
                        AppText(stringResource(R.string.scene_media_analysis_reasoning), style = LegadoTheme.typography.titleSmall)
                         SceneMediaCopyableText(task.analysisReasoning, clipboard)
                    }
                    if (task.analysisResponse.isNotBlank()) {
                        AppText(stringResource(R.string.scene_media_analysis_response), style = LegadoTheme.typography.titleSmall)
                         SceneMediaCopyableText(task.analysisResponse, clipboard)
                    }
                    if (task.imageRequest.isNotBlank()) {
                        AppText(stringResource(R.string.scene_media_image_request), style = LegadoTheme.typography.titleSmall)
                         SceneMediaCopyableText(task.imageRequest, clipboard)
                    }
                    if (task.imageResponse.isNotBlank()) {
                        AppText(stringResource(R.string.scene_media_image_response), style = LegadoTheme.typography.titleSmall)
                         SceneMediaCopyableText(task.imageResponse, clipboard)
                    }
                }
            }
            task.prompts.forEachIndexed { index, prompt ->
                if (task.assets.none { it.prompt == prompt }) key(index) {
                    SceneMediaPromptField(
                        state, stringResource(R.string.scene_media_generated_prompt, index + 1), prompt, onIntent,
                        editEnabled = !task.inFlight,
                        description = stringResource(R.string.scene_media_saved_prompt_edit_desc),
                        onSave = { onIntent(SceneMediaIntent.EditSavedPrompt(task.key, it, promptIndex = index)) },
                    )
                }
            }
            if (onRetry != null) SecondaryButton(text = stringResource(R.string.scene_media_retry_chapter), onClick = onRetry)
            else if (!task.complete && task.error != null && task.retryable && task.bookUrl.isNotBlank() && task.bookUrl != state.currentBookUrl) {
                AppText(stringResource(R.string.scene_media_retry_open_book), color = LegadoTheme.colorScheme.onSurfaceVariant)
            }
            if (onDelete != null) SecondaryButton(text = stringResource(R.string.scene_media_delete), onClick = onDelete)
        }
    }
}

@Composable
private fun SceneMediaCopyableText(text: String, clipboard: androidx.compose.ui.platform.ClipboardManager) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AppText(text, Modifier.fillMaxWidth())
        SecondaryButton(
            text = stringResource(R.string.copy_text),
            onClick = { clipboard.setText(AnnotatedString(text)) },
        )
    }
}

@Composable
private fun SceneMediaPreview(asset: SceneMediaAssetUi, onOpenVideo: ((String) -> Unit)?, onLongPress: () -> Unit) {
    val label = stringResource(if (asset.kind == SceneMediaKind.VIDEO) R.string.scene_media_video else R.string.scene_media_image)
    val video = asset.videoUri?.takeIf { it.startsWith("file:///") }
    val play = if (asset.kind == SceneMediaKind.VIDEO && video != null && onOpenVideo != null) {
        { onOpenVideo(video) }
    } else null
    val preview = asset.previewUri?.takeIf { it.startsWith("file:///") }
    var previewFailed by remember(preview) { mutableStateOf(false) }
    if (preview == null || previewFailed) {
        AppText(label)
        AppText(stringResource(R.string.load_failed), color = LegadoTheme.colorScheme.onSurfaceVariant)
        if (play != null) SecondaryButton(text = stringResource(R.string.play_video), onClick = play)
    } else {
        val playLabel = stringResource(R.string.play_video)
        Column(
            modifier = if (play != null) Modifier.clickable(role = Role.Button, onClickLabel = playLabel, onClick = play)
                else Modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AsyncImage(
                model = preview,
                contentDescription = if (play != null) null else label,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(200.dp).combinedClickable(onClick = { play?.invoke() }, onLongClick = onLongPress),
                onError = { previewFailed = true },
            )
            if (play != null) AppText(playLabel, modifier = Modifier.padding(vertical = 12.dp))
        }
    }
}
