package io.legado.app.feature.illustration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import io.legado.app.R
import io.legado.app.domain.model.SceneMediaKind
import io.legado.app.domain.model.SceneMediaPlacement
import io.legado.app.domain.model.SceneMediaPromptFormat
import io.legado.app.domain.model.SceneMediaPreset
import io.legado.app.domain.model.SceneMediaPresetCategory
import io.legado.app.domain.model.SceneMediaPresetEntry
import io.legado.app.domain.model.SceneMediaPromptTarget
import io.legado.app.domain.model.SceneMediaPresetRequest
import io.legado.app.domain.model.SceneVisualState
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.TinySwitch
import io.legado.app.ui.widget.components.button.SecondaryButton
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.icon.AppIcons
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.DropdownListSettingItem
import io.legado.app.ui.widget.components.settingItem.InputSettingItem
import io.legado.app.ui.widget.components.settingItem.SettingItem
import io.legado.app.ui.widget.components.settingItem.SwitchSettingItem
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.tabRow.CardTabRow
import kotlinx.collections.immutable.persistentListOf
import org.koin.androidx.compose.koinViewModel

@Composable
fun SceneMediaSettingsRoute(viewModel: SceneMediaViewModel = koinViewModel()) {
    SceneMediaSettingsContent(viewModel.uiState.collectAsStateWithLifecycle().value, viewModel::onIntent)
}

private enum class SceneMediaSettingsSection { BASIC, CHARACTERS, PRESETS }

@Composable
fun SceneMediaSettingsContent(state: SceneMediaUiState, onIntent: (SceneMediaIntent) -> Unit) {
    var confirmCurrentRetry by rememberSaveable { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf(SceneMediaSettingsSection.BASIC) }
    if (confirmCurrentRetry) {
        AppAlertDialog(
            show = true,
            title = stringResource(R.string.scene_media_retry_chapter),
            text = stringResource(R.string.scene_media_retry_desc),
            onDismissRequest = { confirmCurrentRetry = false },
            confirmText = stringResource(R.string.confirm),
            dismissText = stringResource(R.string.cancel),
            onDismiss = { confirmCurrentRetry = false },
            onConfirm = {
                onIntent(SceneMediaIntent.Retry)
                confirmCurrentRetry = false
            },
        )
    }

    val sectionTitles = persistentListOf(
        stringResource(R.string.scene_media_section_basic),
        stringResource(R.string.scene_media_section_characters),
        stringResource(R.string.scene_media_section_presets),
    )
    Column {
        SettingItem(
            title = stringResource(if (state.translatingPrompts) R.string.scene_media_prompt_translation_loading else R.string.scene_media_translate_prompts),
            description = stringResource(R.string.scene_media_translate_prompts_desc),
            enabled = state.canTranslatePrompts,
            onClick = { onIntent(SceneMediaIntent.TranslatePrompts) },
        )
        state.message?.let { AppText(it, modifier = Modifier.padding(16.dp)) }
        CardTabRow(
            tabTitles = sectionTitles,
            selectedTabIndex = section.ordinal,
            onTabSelected = { section = SceneMediaSettingsSection.entries[it] },
        )
        when (section) {
            SceneMediaSettingsSection.BASIC -> SceneMediaBasicSettingsContent(state, onIntent, onRetry = { confirmCurrentRetry = true })
            SceneMediaSettingsSection.CHARACTERS -> {
                state.currentBookUrl?.let { bookUrl ->
                    key(bookUrl) { SceneMediaBookSettingsContent(state, bookUrl, onIntent) }
                }
                SceneMediaCharacterSettingsContent(state, state.currentBookUrl, onIntent)
            }
            SceneMediaSettingsSection.PRESETS -> SceneMediaPresetSettingsContent(state, onIntent)
        }
    }
}

@Composable
private fun SceneMediaBasicSettingsContent(
    state: SceneMediaUiState,
    onIntent: (SceneMediaIntent) -> Unit,
    onRetry: () -> Unit,
) {
    val settings = state.settings
    val availableMediaModels = state.models.filter { if (settings.kind == SceneMediaKind.IMAGE) it.image else it.video }
    val mediaModelOptions = availableMediaModels.toMutableList().apply {
        if (settings.modelId.isNotBlank() && none { it.id == settings.modelId }) {
            add(SceneMediaModelOption(settings.modelId, settings.modelId, text = false, image = settings.kind == SceneMediaKind.IMAGE, video = settings.kind == SceneMediaKind.VIDEO))
        }
    }
    val textModels = state.models.filter { it.text }
    val textModelOptions = textModels.toMutableList().apply {
        if (settings.textModelId.isNotBlank() && none { it.id == settings.textModelId }) {
            add(SceneMediaModelOption(settings.textModelId, settings.textModelId, text = true, image = false, video = false))
        }
    }
    val deepModelOptions = textModelOptions.toMutableList().apply {
        if (settings.deepVisualModelId.isNotBlank() && none { it.id == settings.deepVisualModelId }) {
            add(SceneMediaModelOption(settings.deepVisualModelId, settings.deepVisualModelId, text = true, image = false, video = false))
        }
    }
    SplicedColumnGroup(title = stringResource(R.string.scene_media_models_group)) {
        DropdownListSettingItem(
            title = stringResource(R.string.scene_media_kind),
            selectedValue = settings.kind.name,
            displayEntries = arrayOf(stringResource(R.string.scene_media_image), stringResource(R.string.scene_media_video)),
            entryValues = arrayOf(SceneMediaKind.IMAGE.name, SceneMediaKind.VIDEO.name),
            onValueChange = { value -> SceneMediaKind.entries.firstOrNull { it.name == value }?.let { onIntent(SceneMediaIntent.Kind(it)) } },
        )
        DropdownListSettingItem(
            title = stringResource(R.string.scene_media_model),
            selectedValue = settings.modelId,
            displayEntries = (listOf(stringResource(R.string.scene_media_choose_model)) + mediaModelOptions.map { it.name }).toTypedArray(),
            entryValues = (listOf("") + mediaModelOptions.map { it.id }).toTypedArray(),
            description = if (availableMediaModels.isEmpty()) stringResource(R.string.scene_media_empty_models) else stringResource(R.string.scene_media_model_desc),
            onValueChange = { onIntent(SceneMediaIntent.Model(it)) },
        )
        ClickableSettingItem(
            title = stringResource(if (state.promptAdjustmentLoading) R.string.scene_media_analyze_prompts_loading else R.string.scene_media_analyze_prompts),
            description = stringResource(R.string.scene_media_analyze_prompts_desc),
            onClick = { if (!state.promptAdjustmentLoading) onIntent(SceneMediaIntent.AnalyzePromptAdjustment) },
        )
        DropdownListSettingItem(
            title = stringResource(R.string.scene_media_text_model),
            selectedValue = settings.textModelId,
            displayEntries = (listOf(stringResource(R.string.scene_media_default_model)) + textModelOptions.map { it.name }).toTypedArray(),
            entryValues = (listOf("") + textModelOptions.map { it.id }).toTypedArray(),
            onValueChange = { onIntent(SceneMediaIntent.TextModel(it)) },
        )
        SwitchSettingItem(
            title = stringResource(R.string.scene_media_deep_profile_enable),
            checked = settings.deepVisualEnabled,
            onCheckedChange = { onIntent(SceneMediaIntent.DeepVisualEnabled(it)) },
        )
        DropdownListSettingItem(
            title = stringResource(R.string.scene_media_deep_profile_model),
            selectedValue = settings.deepVisualModelId,
            displayEntries = (listOf(stringResource(R.string.scene_media_text_model)) + deepModelOptions.map { it.name }).toTypedArray(),
            entryValues = (listOf("") + deepModelOptions.map { it.id }).toTypedArray(),
            description = stringResource(R.string.scene_media_deep_profile_model_desc),
            onValueChange = { onIntent(SceneMediaIntent.DeepVisualModel(it)) },
        )
        DropdownListSettingItem(
            title = stringResource(R.string.scene_media_deep_profile_interval),
            selectedValue = settings.deepVisualIntervalChapters.toString(),
            displayEntries = (1..20).map(Int::toString).toTypedArray(),
            entryValues = (1..20).map(Int::toString).toTypedArray(),
            description = stringResource(R.string.scene_media_deep_profile_interval_desc),
            onValueChange = { it.toIntOrNull()?.let { value -> onIntent(SceneMediaIntent.DeepVisualInterval(value)) } },
        )
        DropdownListSettingItem(
            title = stringResource(R.string.scene_media_deep_profile_window),
            selectedValue = settings.deepVisualWindowChapters.toString(),
            displayEntries = (1..20).map(Int::toString).toTypedArray(),
            entryValues = (1..20).map(Int::toString).toTypedArray(),
            description = stringResource(R.string.scene_media_deep_profile_window_desc),
            onValueChange = { it.toIntOrNull()?.let { value -> onIntent(SceneMediaIntent.DeepVisualWindow(value)) } },
        )
        SceneMediaPromptField(
            state = state,
            title = stringResource(R.string.scene_media_deep_profile_prompt),
            source = settings.deepVisualPrompt,
            onIntent = onIntent,
            description = stringResource(R.string.scene_media_deep_profile_prompt_desc),
            onSave = { onIntent(SceneMediaIntent.DeepVisualPrompt(it)) },
        )
        if (state.deepVisualProgress.active || state.deepVisualProgress.error != null || state.deepVisualProgress.rawResponse.isNotBlank()) {
            SplicedColumnGroup(title = stringResource(R.string.scene_media_deep_profile_progress)) {
                AppText(state.deepVisualProgress.chapterTitle, modifier = Modifier.padding(horizontal = 16.dp))
                LinearProgressIndicator(
                    progress = { if (state.deepVisualProgress.totalChapters <= 0) 0f else state.deepVisualProgress.completedChapters.toFloat() / state.deepVisualProgress.totalChapters },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                AppText("${state.deepVisualProgress.completedChapters}/${state.deepVisualProgress.totalChapters}", modifier = Modifier.padding(horizontal = 16.dp))
                state.deepVisualProgress.error?.let { AppText(it, color = LegadoTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
                TextButton(onClick = { onIntent(SceneMediaIntent.ToggleDeepVisualReasoning) }) {
                    Text(stringResource(if (state.deepVisualReasoningExpanded) R.string.scene_media_deep_profile_hide_reasoning else R.string.scene_media_deep_profile_show_reasoning))
                }
                if (state.deepVisualReasoningExpanded) {
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppText(stringResource(R.string.scene_media_deep_profile_reasoning), style = LegadoTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp))
                            AppText(state.deepVisualProgress.reasoning, modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp))
                            AppText(stringResource(R.string.scene_media_deep_profile_raw_response), style = LegadoTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp))
                            AppText(state.deepVisualProgress.rawResponse, modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp))
                        }
                    }
                }
            }
        }
        DropdownListSettingItem(
            title = stringResource(R.string.scene_media_prompt_format),
            selectedValue = settings.promptFormat.name,
            displayEntries = arrayOf(stringResource(R.string.scene_media_prompt_format_natural), stringResource(R.string.scene_media_prompt_format_tags)),
            entryValues = arrayOf(SceneMediaPromptFormat.NATURAL_LANGUAGE.name, SceneMediaPromptFormat.TAGS.name),
            onValueChange = { value -> SceneMediaPromptFormat.entries.firstOrNull { it.name == value }?.let { onIntent(SceneMediaIntent.PromptFormat(it)) } },
        )
        if (settings.kind == SceneMediaKind.IMAGE) {
            val selectedImageModelAvailable = availableMediaModels.any { it.id == settings.modelId }
            SettingItem(
                title = stringResource(if (state.imageTestRunning) R.string.scene_media_testing_image else R.string.scene_media_test_image),
                description = stringResource(
                    if (selectedImageModelAvailable) R.string.scene_media_test_image_desc
                    else R.string.scene_media_test_image_unavailable,
                ),
                enabled = selectedImageModelAvailable && !state.imageTestRunning,
                onClick = { if (selectedImageModelAvailable && !state.imageTestRunning) onIntent(SceneMediaIntent.TestImage) },
            )
            state.imageTestError?.let { AppText(it, color = LegadoTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
            state.imageTestResult?.let { result ->
                AppText(stringResource(R.string.scene_media_test_image_success), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                AppText(
                    stringResource(
                        R.string.scene_media_test_image_metadata,
                        result.generationHttpStatus?.toString() ?: "—",
                        result.downloadHttpStatus?.toString() ?: "—",
                        result.width,
                        result.height,
                        result.byteCount,
                        result.mimeType,
                    ),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }
    }
    state.promptAdjustmentError?.let { AppText(it, color = LegadoTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
    state.promptAdjustment?.let { proposal ->
        AppAlertDialog(
            show = true,
            title = stringResource(R.string.scene_media_analyze_prompts_result),
            text = listOfNotNull(
                proposal.positivePrompt?.let { "Positive: $it" },
                proposal.negativePrompt?.let { "Negative: $it" },
                proposal.style?.let { "Style: $it" },
                proposal.rationale.takeIf(String::isNotBlank)?.let { "Why: $it" },
                proposal.rules.takeIf { it.isNotEmpty() }?.let { "Rules: ${it.joinToString { rule -> rule.name }}" },
            ).joinToString("\n\n"),
            confirmText = stringResource(R.string.scene_media_analyze_prompts_confirm),
            dismissText = stringResource(R.string.scene_media_analyze_prompts_reject),
            onDismissRequest = { onIntent(SceneMediaIntent.RejectPromptAdjustment) },
            onDismiss = { onIntent(SceneMediaIntent.RejectPromptAdjustment) },
            onConfirm = { onIntent(SceneMediaIntent.ConfirmPromptAdjustment) },
        )
    }
    SplicedColumnGroup(title = stringResource(R.string.scene_media_generation_group)) {
        SwitchSettingItem(
            title = stringResource(R.string.scene_media_enable),
            checked = settings.enabled,
            onCheckedChange = { onIntent(SceneMediaIntent.Enable(it)) },
        )
        DropdownListSettingItem(
            title = stringResource(R.string.scene_media_lookahead),
            selectedValue = settings.lookahead.toString(),
            displayEntries = (1..20).map(Int::toString).toTypedArray(),
            entryValues = (1..20).map(Int::toString).toTypedArray(),
            description = stringResource(R.string.scene_media_lookahead_desc),
            onValueChange = { it.toIntOrNull()?.let { value -> onIntent(SceneMediaIntent.Lookahead(value)) } },
        )
        DropdownListSettingItem(
            title = stringResource(R.string.scene_media_limit),
            selectedValue = settings.sceneLimit.toString(),
            displayEntries = (1..3).map(Int::toString).toTypedArray(),
            entryValues = (1..3).map(Int::toString).toTypedArray(),
            description = stringResource(R.string.scene_media_limit_desc),
            onValueChange = { it.toIntOrNull()?.let { value -> onIntent(SceneMediaIntent.Limit(value)) } },
        )
        DropdownListSettingItem(
            title = stringResource(R.string.scene_media_preset),
            selectedValue = settings.preset.name,
            displayEntries = arrayOf(stringResource(R.string.scene_media_director), stringResource(R.string.scene_media_illustration)),
            entryValues = arrayOf(SceneMediaPreset.DIRECTOR.name, SceneMediaPreset.ILLUSTRATION.name),
            onValueChange = { value -> SceneMediaPreset.entries.firstOrNull { it.name == value }?.let { onIntent(SceneMediaIntent.Preset(it)) } },
        )
        DropdownListSettingItem(
            title = stringResource(R.string.scene_media_placement),
            selectedValue = settings.placement.name,
            displayEntries = arrayOf(stringResource(R.string.scene_media_scene), stringResource(R.string.scene_media_start), stringResource(R.string.scene_media_end)),
            entryValues = arrayOf(SceneMediaPlacement.SCENE.name, SceneMediaPlacement.START.name, SceneMediaPlacement.END.name),
            description = stringResource(R.string.scene_media_placement_desc),
            onValueChange = { value -> SceneMediaPlacement.entries.firstOrNull { it.name == value }?.let { onIntent(SceneMediaIntent.Placement(it)) } },
        )
        if (settings.kind == SceneMediaKind.IMAGE) {
            DropdownListSettingItem(
                title = stringResource(R.string.scene_media_aspect_ratio),
                selectedValue = settings.imageAspectRatio,
                displayEntries = arrayOf(stringResource(R.string.scene_media_aspect_ratio_auto), "1:1", "3:4", "4:3", "9:16", "16:9"),
                entryValues = arrayOf("", "1:1", "3:4", "4:3", "9:16", "16:9"),
                description = stringResource(R.string.scene_media_aspect_ratio_desc),
                onValueChange = { onIntent(SceneMediaIntent.ImageAspectRatio(it)) },
            )
            InputSettingItem(
                title = stringResource(R.string.scene_media_image_timeout),
                value = settings.imageTimeoutSeconds.toString(),
                defaultValue = "600",
                description = stringResource(R.string.scene_media_image_timeout_desc),
                onConfirm = { it.toIntOrNull()?.let { value -> onIntent(SceneMediaIntent.ImageTimeout(value)) } },
            )
            InputSettingItem(
                title = stringResource(R.string.scene_media_image_size),
                value = settings.imageSize,
                defaultValue = "",
                description = stringResource(R.string.scene_media_image_size_desc),
                onConfirm = { onIntent(SceneMediaIntent.ImageSize(it)) },
            )
            InputSettingItem(
                title = stringResource(R.string.scene_media_seed),
                value = settings.imageSeed?.toString().orEmpty(),
                defaultValue = "",
                description = stringResource(R.string.scene_media_seed_desc),
                onConfirm = { value ->
                    val seed = if (value.isBlank()) null else value.trim().toLongOrNull()?.takeIf { it >= 0L }
                    if (value.isBlank() || seed != null) onIntent(SceneMediaIntent.ImageSeed(seed))
                },
            )
        }
        if (state.currentChapterIndex != null) ClickableSettingItem(
            title = stringResource(R.string.scene_media_retry_chapter),
            description = stringResource(R.string.scene_media_retry_desc),
            onClick = onRetry,
        )
        SceneMediaPromptField(
            state, stringResource(R.string.scene_media_positive), settings.positivePrompt, onIntent,
            description = stringResource(R.string.scene_media_positive_desc),
            onSave = { onIntent(SceneMediaIntent.Positive(it)) },
        )
        SceneMediaPromptField(
            state, stringResource(R.string.scene_media_negative), settings.negativePrompt, onIntent,
            onSave = { onIntent(SceneMediaIntent.Negative(it)) },
        )
        SceneMediaPromptField(
            state, stringResource(R.string.scene_media_content_guard), settings.contentGuard, onIntent,
            description = stringResource(R.string.scene_media_content_guard_desc),
            onSave = { onIntent(SceneMediaIntent.ContentGuard(it)) },
        )
        SceneMediaPromptField(
            state, stringResource(R.string.scene_media_book_style), settings.style, onIntent,
            description = stringResource(R.string.scene_media_book_style_desc),
            onSave = { onIntent(SceneMediaIntent.Style(it)) },
        )
    }
}

@Composable
private fun SceneMediaBookSettingsContent(
    state: SceneMediaUiState,
    bookUrl: String,
    onIntent: (SceneMediaIntent) -> Unit,
) {
    val settings = state.settings
    val book = settings.bookSettings[bookUrl]
    SplicedColumnGroup(title = stringResource(R.string.scene_media_book_style)) {
        val styleLabel = stringResource(R.string.scene_media_book_style)
        SceneMediaPromptField(
            state, styleLabel, book?.style ?: settings.style, onIntent,
            description = stringResource(R.string.scene_media_book_style_desc),
            onSave = { onIntent(SceneMediaIntent.BookStyle(it)) },
        )
        if (book?.style != null) ClickableSettingItem(
            title = stringResource(R.string.scene_media_inherit_style),
            onClick = { onIntent(SceneMediaIntent.ResetBookStyle) },
        )
    }
    SplicedColumnGroup(title = stringResource(R.string.scene_media_world_style)) {
        val worldStyle = state.worldStyle
        SceneMediaPromptField(
            state = state,
            title = stringResource(R.string.scene_media_world_style_generation_prompt),
            source = settings.worldStyleGenerationPrompt,
            onIntent = onIntent,
            description = stringResource(R.string.scene_media_world_style_generation_prompt_desc),
            onSave = { onIntent(SceneMediaIntent.WorldStyleGenerationPrompt(it)) },
        )
        SceneMediaPromptField(
            state = state,
            title = stringResource(R.string.scene_media_world_style_edit),
            source = worldStyle?.visualStyle.orEmpty(),
            onIntent = onIntent,
            description = stringResource(R.string.scene_media_world_style_edit_desc),
            onSave = { onIntent(SceneMediaIntent.WorldStyle(it)) },
        )
        worldStyle?.genre?.takeIf(String::isNotBlank)?.let {
            AppText(stringResource(R.string.scene_media_world_style_genre, it), modifier = Modifier.padding(horizontal = 16.dp))
        }
        worldStyle?.summary?.takeIf(String::isNotBlank)?.let {
            AppText(it, modifier = Modifier.padding(horizontal = 16.dp))
        }
        if (worldStyle == null) {
            AppText(stringResource(R.string.scene_media_world_style_empty), modifier = Modifier.padding(horizontal = 16.dp))
        }
        state.worldStyleError?.let { error ->
            AppText(error, color = LegadoTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
        }
        ClickableSettingItem(
            title = stringResource(if (state.worldStyleGenerating) R.string.scene_media_world_style_generating else R.string.scene_media_world_style_generate),
            description = stringResource(R.string.scene_media_world_style_desc),
            onClick = { if (!state.worldStyleGenerating) onIntent(SceneMediaIntent.GenerateWorldStyle) },
        )
    }
}

@Composable
private fun SceneMediaCharacterSettingsContent(
    state: SceneMediaUiState,
    bookUrl: String?,
    onIntent: (SceneMediaIntent) -> Unit,
) {
    val settings = state.settings
    val book = bookUrl?.let(settings.bookSettings::get)
    val useProfiles = book?.useCharacterProfiles ?: settings.useCharacterProfiles
    val savedCharacterPrompt = book?.characterPrompt ?: settings.characterPrompt
    val mergedCharacterPrompt = buildString {
        append(savedCharacterPrompt)
        state.characterReferences.forEach { reference ->
            val details = listOfNotNull(
                reference.animePrototype.takeIf(String::isNotBlank)?.let { "anime/game reference: $it" },
                reference.appearance.takeIf(String::isNotBlank),
                reference.clothing.takeIf(String::isNotBlank)?.let { "clothing: $it" },
                reference.sceneItemPrompt.takeIf(String::isNotBlank),
            )
            if (details.isNotEmpty() && !toString().contains("${reference.name}:")) {
                append("\n${reference.name}: ${details.joinToString("; ")}")
            }
        }
        state.visualProfiles.forEach { profile ->
            val prompt = profile.manualPrompt ?: profile.displayPrompt
            if (prompt.isNotBlank() && !toString().contains("${profile.name}:")) {
                append("\n${profile.name}: $prompt")
            }
        }
    }.trim()
    var selectedProfile by rememberSaveable { mutableStateOf<String?>(null) }
    var visualProfilesExpanded by rememberSaveable { mutableStateOf(true) }
    var storyLineExpanded by rememberSaveable { mutableStateOf(false) }
    val visualProfileSearch = rememberTextFieldState()
    val profile = state.visualProfiles.firstOrNull { it.id == selectedProfile }
    if (profile != null && bookUrl != null) {
        SceneVisualProfileDialog(
            state = state,
            profile = profile,
            onIntent = onIntent,
            onDismiss = { selectedProfile = null },

            onAppearance = { onIntent(SceneMediaIntent.EditVisualProfileAppearance(bookUrl, profile.id, it)) },
            onState = { values -> onIntent(SceneMediaIntent.EditVisualProfileState(bookUrl, profile.id, values[0], values[1], "", "", values[2])) },
            onResetState = { onIntent(SceneMediaIntent.ResetVisualProfileState(bookUrl, profile.id)) },


        )
    }
    SplicedColumnGroup(title = stringResource(R.string.scene_media_character_options)) {
        SwitchSettingItem(
            title = stringResource(R.string.scene_media_character_profiles),
            checked = useProfiles,
            onCheckedChange = { onIntent(SceneMediaIntent.UseCharacterProfiles(it)) },
        )
        SwitchSettingItem(
            title = stringResource(R.string.scene_media_character_references),
            checked = book?.useCharacterReferences ?: settings.useCharacterReferences,
            enabled = useProfiles,
            onCheckedChange = { onIntent(SceneMediaIntent.UseCharacterReferences(it)) },
        )
        SwitchSettingItem(
            title = stringResource(R.string.scene_media_auto_visual_profiles),
            description = stringResource(R.string.scene_media_auto_visual_profiles_desc),
            checked = useProfiles && (book?.autoVisualProfiles ?: settings.autoVisualProfiles),
            enabled = useProfiles,
            onCheckedChange = { onIntent(SceneMediaIntent.AutoVisualProfiles(it)) },
        )
        SceneMediaPromptField(
            state, stringResource(R.string.scene_media_character_prompt), mergedCharacterPrompt, onIntent,
            onSave = { onIntent(SceneMediaIntent.CharacterPrompt(it)) },
        )
        AppText(stringResource(R.string.scene_media_prompt_layers_title), modifier = Modifier.padding(16.dp))
        AppText(stringResource(R.string.scene_media_prompt_layers_desc), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        AppText(stringResource(R.string.scene_media_prompt_budget_desc), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    }
    if (bookUrl != null) {
        val chapterStoryline = state.visualProfiles.flatMap { profile ->
            profile.timeline.map { entry -> entry.chapter to entry }
        }.groupBy({ it.first }, { it.second })
            .toSortedMap(reverseOrder())
            .mapValues { (_, rows) ->
                val latest = rows.maxByOrNull { it.sceneOrder } ?: rows.lastOrNull()
                latest?.let { entry ->
                    val title = entry.chapterTitle.ifBlank { "第${entry.chapter + 1}章" }
                    val body = entry.summary
                        .replace(Regex("(?i)appearance=|clothing=|expression=|action=|relationships=|evidence="), "")
                        .replace(Regex("(?i)before:|after:|evidence:"), "")
                        .replace(Regex(";\\s*"), "；")
                        .trim(' ', ';', '；')
                    val extra = listOfNotNull(
                        entry.location.takeIf(String::isNotBlank)?.let { "地点：$it" },
                        entry.peoplePositions.takeIf(String::isNotBlank)?.let { "人物动作：$it" },
                        entry.stateChanges.takeIf(String::isNotBlank)?.let { "事件变化：$it" },
                    ).joinToString("；")
                    listOfNotNull(
                        title,
                        listOfNotNull(body.takeIf(String::isNotBlank)?.let { "事件摘要：$it" }, extra.takeIf(String::isNotBlank))
                            .joinToString("；").takeIf(String::isNotBlank),
                    ).joinToString("：")
                }.orEmpty()
            }
        SplicedColumnGroup(title = stringResource(R.string.scene_media_chapter_storyline)) {
            ClickableSettingItem(
                title = stringResource(if (storyLineExpanded) R.string.scene_media_chapter_storyline_hide else R.string.scene_media_chapter_storyline_show),
                description = stringResource(R.string.scene_media_chapter_storyline_desc),
                onClick = { storyLineExpanded = !storyLineExpanded },
            )
            if (storyLineExpanded) {
                chapterStoryline.forEach { (chapter, summary) ->
                    SelectionContainer {
                        AppText(summary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                }
            }
        }
        SplicedColumnGroup(title = stringResource(R.string.scene_media_visual_profiles)) {
            ClickableSettingItem(
                title = stringResource(R.string.scene_media_visual_profiles),
                description = stringResource(R.string.scene_media_visual_profile_count, state.visualProfiles.size),
                onClick = { visualProfilesExpanded = !visualProfilesExpanded },
            )
            if (visualProfilesExpanded) {
                AppTextField(
                    state = visualProfileSearch,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    label = stringResource(R.string.scene_media_visual_profile_search),
                    lineLimits = TextFieldLineLimits.SingleLine,
                )
                val query = visualProfileSearch.text.toString().trim()
                val visibleProfiles = state.visualProfiles.filter { item ->
                    query.isBlank() || listOfNotNull(
                        item.name, item.race, item.manualGender ?: item.gender, item.animeReference,
                        item.observed, item.assumptions, item.stableAppearance, item.displayPrompt,
                        item.currentClothing, item.currentExpression, item.currentItemState,
                        item.timeline.joinToString(" ") { it.summary + " " + it.stateChanges },
                    ).any { it.contains(query, ignoreCase = true) }
                }
                if (visibleProfiles.isEmpty()) AppText(stringResource(R.string.scene_media_visual_profiles_empty), modifier = Modifier.padding(16.dp))
                visibleProfiles.forEach { item ->
                    key(item.id) {
                        ClickableSettingItem(
                            title = item.name,
                            description = listOfNotNull(
                                item.animeReference?.takeIf(String::isNotBlank)?.let { stringResource(R.string.scene_media_visual_profile_anime_reference, it) },
                                item.observed.takeIf(String::isNotBlank)?.take(100),
                                if (item.edited) stringResource(R.string.scene_media_visual_profile_edited)
                                else stringResource(R.string.scene_media_visual_profile_source, item.chapterIndex + 1),
                            ).joinToString("\n"),
                            onClick = { selectedProfile = item.id },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SceneVisualProfileDialog(
    state: SceneMediaUiState,
    profile: SceneVisualProfileUi,
    onIntent: (SceneMediaIntent) -> Unit,
    onDismiss: () -> Unit,
    onAppearance: (String?) -> Unit,
    onState: (List<String>) -> Unit,
    onResetState: () -> Unit,
) {
    var showTimeline by rememberSaveable(profile.id) { mutableStateOf(false) }
    var showRelationships by rememberSaveable(profile.id) { mutableStateOf(false) }
    AppAlertDialog(
        show = true,
        title = stringResource(R.string.scene_media_visual_profiles),
        onDismissRequest = onDismiss,
        confirmText = stringResource(R.string.close),
        onConfirm = onDismiss,
        content = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppText(stringResource(R.string.scene_media_visual_profile_kind, profile.kind))
                SceneMediaProfileEditorField(
                    R.string.scene_media_visual_profile_gender_label,
                    profile.manualGender ?: profile.gender,
                    onSave = { value -> state.currentBookUrl?.let { onIntent(SceneMediaIntent.EditVisualProfileGender(it, profile.id, value.trim().ifBlank { "unknown" })) } },
                )
                AppText(stringResource(R.string.scene_media_visual_profile_race_help), style = LegadoTheme.typography.bodySmall)
                SceneMediaProfileEditorField(
                    R.string.scene_media_visual_profile_race_label,
                    profile.manualRace ?: profile.race,
                    onSave = { value -> state.currentBookUrl?.let { onIntent(SceneMediaIntent.EditVisualProfileRace(it, profile.id, value.trim().ifBlank { "unknown" })) } },
                )
                SceneMediaProfileEditorField(
                    R.string.scene_media_visual_profile_anime_reference,
                    profile.animeReference.orEmpty(),
                    onSave = { value -> state.currentBookUrl?.let { onIntent(SceneMediaIntent.EditVisualProfileAnimeReference(it, profile.id, value.trim())) } },
                )
                SceneMediaProfileEditorField(
                    R.string.scene_media_visual_profile_appearance,
                    profile.manualAppearance ?: profile.stableAppearance,
                    onSave = { onAppearance(it.ifBlank { null }) },
                )
                val stateFields = listOf(
                    R.string.scene_media_state_clothing to profile.currentClothing,
                    R.string.scene_media_state_expression to profile.currentExpression,
                    R.string.scene_media_state_item to profile.currentItemState,
                )
                stateFields.forEachIndexed { index, (label, value) ->
                    SceneMediaProfileEditorField(label, value) { updated ->
                        val values = stateFields.map { it.second }.toMutableList().also { it[index] = updated }
                        onState(listOf(values[0], values[1], "", "", values[2]))
                    }
                }
                profile.customAttributes.forEach { attribute ->
                    SceneMediaProfileEditorField(attribute.name, attribute.value) { value ->
                        state.currentBookUrl?.let { bookUrl ->
                            onIntent(SceneMediaIntent.EditVisualProfileAttribute(bookUrl, profile.id, attribute.name, value))
                        }
                    }
                }
                InputSettingItem(
                    title = stringResource(R.string.scene_media_visual_profile_add_attribute),
                    value = "",
                    defaultValue = "",
                    description = stringResource(R.string.scene_media_visual_profile_add_attribute_desc),
                    onConfirm = { name ->
                        state.currentBookUrl?.let { bookUrl ->
                            if (name.isNotBlank()) onIntent(SceneMediaIntent.AddVisualProfileAttribute(bookUrl, profile.id, name))
                        }
                    },
                )
                ClickableSettingItem(
                    title = stringResource(if (showRelationships) R.string.scene_media_visual_profile_hide_relationships else R.string.scene_media_visual_profile_show_relationships),
                    description = if (profile.relationships.isBlank()) stringResource(R.string.scene_media_visual_profile_relationships_empty)
                    else stringResource(R.string.scene_media_visual_profile_relationships_count, profile.relationships.split(';').count { it.isNotBlank() }),
                    onClick = { showRelationships = !showRelationships },
                )
                if (showRelationships && profile.relationships.isNotBlank()) AppText(profile.relationships)
                ClickableSettingItem(
                    title = stringResource(if (showTimeline) R.string.scene_media_visual_profile_hide_timeline else R.string.scene_media_visual_profile_show_timeline),
                    description = stringResource(R.string.scene_media_visual_profile_timeline),
                    onClick = { showTimeline = !showTimeline },
                )
                if (showTimeline) {
                    if (profile.timeline.isEmpty()) {
                        AppText(stringResource(R.string.scene_media_visual_profile_timeline_empty), style = LegadoTheme.typography.bodySmall)
                    } else profile.timeline.forEach { entry ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            AppText(stringResource(R.string.scene_media_visual_profile_timeline_chapter, entry.chapter + 1), style = LegadoTheme.typography.labelLarge)
                            if (entry.summary.isNotBlank()) AppText(entry.summary)
                            if (entry.stateChanges.isNotBlank()) AppText("状态变化：${entry.stateChanges}")
                            if (entry.evidence.isNotBlank()) AppText("依据：${entry.evidence}", style = LegadoTheme.typography.bodySmall)
                        }
                    }
                }
                ClickableSettingItem(
                    title = stringResource(R.string.scene_media_visual_profile_clear_state),
                    onClick = onResetState,
                )
            }
        },
    )
}

@Composable
private fun SceneMediaProfileEditorField(label: Int, initial: String, onSave: (String) -> Unit) =
    SceneMediaProfileEditorField(stringResource(label), initial, onSave)

@Composable
private fun SceneMediaProfileEditorField(
    label: String,
    initial: String,
    onSave: (String) -> Unit,
) {
    var editing by rememberSaveable(label, initial) { mutableStateOf(false) }
    val draft = rememberTextFieldState(initialText = initial)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (editing) {
            AppText(label, style = LegadoTheme.typography.titleSmall)
            AppTextField(
                state = draft,
                modifier = Modifier.fillMaxWidth(),
                label = label,
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 5),
            )
            Row {
                ClickableSettingItem(title = stringResource(R.string.save), onClick = {
                    onSave(draft.text.toString())
                    editing = false
                })
                ClickableSettingItem(title = stringResource(R.string.cancel), onClick = { editing = false })
            }
        } else {
            ClickableSettingItem(
                title = label,
                description = initial.ifBlank { stringResource(R.string.scene_media_prompt_empty) },
                onClick = { editing = true },
            )
        }
    }
}

@Composable
private fun SceneMediaPresetSettingsContent(state: SceneMediaUiState, onIntent: (SceneMediaIntent) -> Unit) {
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<SceneMediaPresetEntry?>(null) }
    SplicedColumnGroup(title = stringResource(R.string.scene_media_presets)) {
        SceneMediaPromptField(
            state, stringResource(R.string.scene_media_selection_rules), state.settings.sceneSelectionPrompt, onIntent,
            description = stringResource(R.string.scene_media_selection_rules_desc),
            onSave = { onIntent(SceneMediaIntent.SceneSelectionPrompt(it)) },
        )
        SceneMediaPromptField(
            state, stringResource(R.string.scene_media_composition_rules), state.settings.compositionPrompt.ifBlank { io.legado.app.data.repository.SCENE_COMPOSITION_RULES }, onIntent,
            description = stringResource(R.string.scene_media_composition_rules_desc),
            onSave = { onIntent(SceneMediaIntent.CompositionPrompt(it)) },
        )
        SceneMediaPromptField(
            state, stringResource(R.string.scene_media_style), state.settings.style, onIntent,
            onSave = { onIntent(SceneMediaIntent.Style(it)) },
        )
        ClickableSettingItem(
            title = stringResource(R.string.scene_media_add_preset),
            description = stringResource(R.string.scene_media_edit_prompt),
            onClick = { showAdd = true },
            trailingContent = {
                AppIcon(AppIcons.Add, contentDescription = stringResource(R.string.scene_media_add_preset))
            },
        )
        state.settings.presets.groupBy { it.category }.forEach { (category, entries) ->
            AppText(presetCategoryLabel(category), style = LegadoTheme.typography.titleSmall)
            entries.forEach { preset ->
                val togglePresetDescription = stringResource(R.string.scene_media_toggle_preset, preset.name)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    ClickableSettingItem(
                        title = preset.name.ifBlank { stringResource(R.string.scene_media_edit_prompt) },
                        description = "${presetRequestLabel(preset.request)}\n${preset.text.take(160)}",
                        modifier = Modifier.weight(1f),
                        onClick = { editing = preset },
                        trailingContent = {
                            TinySwitch(
                                checked = preset.enabled,
                                onCheckedChange = { onIntent(SceneMediaIntent.TogglePreset(preset.id, it)) },
                                modifier = Modifier.semantics { contentDescription = togglePresetDescription },
                            )
                        },
                    )
                    IconButton(onClick = { onIntent(SceneMediaIntent.DeletePreset(preset.id)) }) {
                        AppIcon(AppIcons.Delete, contentDescription = stringResource(R.string.scene_media_delete))
                    }
                }
            }
        }
        SceneMediaPromptField(
            state, stringResource(R.string.scene_media_content_guard), state.settings.contentGuard, onIntent,
            description = stringResource(R.string.scene_media_content_guard_desc),
            onSave = { onIntent(SceneMediaIntent.ContentGuard(it)) },
        )
    }
    if (showAdd) {
        ScenePresetEditorDialog(
            title = stringResource(R.string.scene_media_add_preset),
            initialName = "",
            initialText = "",
            initialCategory = SceneMediaPresetCategory.PROMPT,
            initialRequest = SceneMediaPresetRequest.FINAL_IMAGE_PROMPT,
            onDismiss = { showAdd = false },
            onSave = { name, text, category, request ->
                onIntent(SceneMediaIntent.AddPresetFromDescription(category, name, text, request))
                showAdd = false
            },
            onAi = { name, description, category, request ->
                onIntent(SceneMediaIntent.DraftEnglishPreset(category, description.ifBlank { name }, request))
                showAdd = false
            },
        )
    }
    editing?.let { preset ->
        ScenePresetEditorDialog(
            title = preset.name,
            initialName = preset.name,
            initialText = preset.text,
            initialCategory = preset.category,
            initialRequest = preset.request,
            onDismiss = { editing = null },
            onSave = { name, text, category, request ->
                onIntent(SceneMediaIntent.UpdatePreset(preset.copy(name = name, text = text, category = category, request = request)))
                editing = null
            },
            onAi = { name, description, category, request ->
                onIntent(SceneMediaIntent.DraftPresetEdit(preset.id, category, name, description, request))
                editing = null
            },
        )
    }
}

@Composable
private fun ScenePresetEditorDialog(
    title: String,
    initialName: String,
    initialText: String,
    initialCategory: SceneMediaPresetCategory,
    initialRequest: SceneMediaPresetRequest,
    onDismiss: () -> Unit,
    onSave: (String, String, SceneMediaPresetCategory, SceneMediaPresetRequest) -> Unit,
    onAi: (String, String, SceneMediaPresetCategory, SceneMediaPresetRequest) -> Unit,
) {
    val name = rememberTextFieldState(initialText = initialName)
    val text = rememberTextFieldState(initialText = initialText)
    var categoryName by rememberSaveable { mutableStateOf(initialCategory.name) }
    var requestName by rememberSaveable { mutableStateOf(initialRequest.name) }
    val category = SceneMediaPresetCategory.valueOf(categoryName)
    val request = SceneMediaPresetRequest.valueOf(requestName)
    AppAlertDialog(show = true, title = title, onDismissRequest = onDismiss, confirmText = stringResource(R.string.save), dismissText = stringResource(R.string.cancel), onDismiss = onDismiss, onConfirm = { onSave(name.text.toString(), text.text.toString(), category, request) }, content = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTextField(state = name, modifier = Modifier.fillMaxWidth(), label = stringResource(R.string.scene_media_edit_name))
            DropdownListSettingItem(
                title = stringResource(R.string.scene_media_preset_category),
                selectedValue = categoryName,
                displayEntries = SceneMediaPresetCategory.entries.map(::presetCategoryLabel).toTypedArray(),
                entryValues = SceneMediaPresetCategory.entries.map { it.name }.toTypedArray(),
                onValueChange = { categoryName = it },
            )
            DropdownListSettingItem(
                title = stringResource(R.string.scene_media_preset_request),
                selectedValue = requestName,
                displayEntries = SceneMediaPresetRequest.entries.map(::presetRequestLabel).toTypedArray(),
                entryValues = SceneMediaPresetRequest.entries.map { it.name }.toTypedArray(),
                onValueChange = { requestName = it },
            )
            AppTextField(state = text, modifier = Modifier.fillMaxWidth(), label = stringResource(R.string.scene_media_edit_prompt), lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8))
            SecondaryButton(text = stringResource(R.string.scene_media_draft_english), onClick = { onAi(name.text.toString(), text.text.toString(), category, request) })
        }
    })
}

private fun presetCategoryLabel(category: SceneMediaPresetCategory): String = when (category) {
    SceneMediaPresetCategory.WORLD_BOOK -> "世界书"
    SceneMediaPresetCategory.SCENE_SELECTION -> "AI 场景选择"
    SceneMediaPresetCategory.COMPOSITION -> "构图规则"
    SceneMediaPresetCategory.CHARACTER_POSITION -> "人物位置与动作"
    SceneMediaPresetCategory.CHARACTER_PROFILE -> "人物档案"
    SceneMediaPresetCategory.NEGATIVE_RULE -> "负面规则"
    else -> category.name.replace('_', ' ')
}

private fun presetRequestLabel(request: SceneMediaPresetRequest): String = when (request) {
    SceneMediaPresetRequest.WORLD_STYLE -> "世界书生成请求"
    SceneMediaPresetRequest.SCENE_SELECTION -> "场景选择请求"
    SceneMediaPresetRequest.SCENE_COMPOSITION -> "场景构图请求"
    SceneMediaPresetRequest.CHARACTER_POSITION -> "人物位置与动作请求"
    SceneMediaPresetRequest.CHARACTER_PROFILE -> "人物档案请求"
    SceneMediaPresetRequest.FINAL_VIDEO_PROMPT -> "最终视频提示词请求"
    SceneMediaPresetRequest.FINAL_IMAGE_PROMPT -> "最终图片提示词请求"
}

@Composable
private fun SceneMediaPresetSettings(
    state: SceneMediaUiState,
    preset: SceneMediaPresetEntry,
    categoryLabel: String,
    onIntent: (SceneMediaIntent) -> Unit,
) {
    var edit by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf(false) }
    var delete by rememberSaveable { mutableStateOf(false) }
    val presetName = preset.name.ifBlank { categoryLabel }
    var translation by rememberSaveable { mutableStateOf(false) }
}
