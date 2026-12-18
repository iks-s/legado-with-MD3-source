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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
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
import io.legado.app.domain.model.DEFAULT_SCENE_SELECTION_PROMPT
import io.legado.app.data.repository.SCENE_COMPOSITION_RULES
import io.legado.app.domain.model.SceneMediaPlacement
import io.legado.app.domain.model.SceneMediaPromptFormat
import io.legado.app.domain.model.SceneMediaPreset
import io.legado.app.domain.model.SceneMediaPresetCategory
import io.legado.app.domain.model.SceneMediaPresetEntry
import io.legado.app.domain.model.SceneMediaPromptTarget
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
    var selectedProfile by rememberSaveable { mutableStateOf<String?>(null) }
    val profile = state.visualProfiles.firstOrNull { it.id == selectedProfile }
    if (profile != null && bookUrl != null) {
        SceneVisualProfileDialog(
            state = state,
            profile = profile,
            onIntent = onIntent,
            onDismiss = { selectedProfile = null },
            onPrompt = { onIntent(SceneMediaIntent.EditVisualProfile(bookUrl, profile.id, it)) },
            onAppearance = { onIntent(SceneMediaIntent.EditVisualProfileAppearance(bookUrl, profile.id, it)) },
            onState = { values -> onIntent(SceneMediaIntent.EditVisualProfileState(bookUrl, profile.id, values[0], values[1], values[2], values[3], values[4])) },
            onResetState = { onIntent(SceneMediaIntent.ResetVisualProfileState(bookUrl, profile.id)) },
            onReset = { onIntent(SceneMediaIntent.EditVisualProfile(bookUrl, profile.id, null)) },
            onGenerate = { if (!state.visualProfileAiLoading) onIntent(SceneMediaIntent.AnalyzeVisualProfile(profile.id)) },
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
            state, stringResource(R.string.scene_media_character_prompt), book?.characterPrompt ?: settings.characterPrompt, onIntent,
            onSave = { onIntent(SceneMediaIntent.CharacterPrompt(it)) },
        )
        AppText(stringResource(R.string.scene_media_prompt_layers_title), modifier = Modifier.padding(16.dp))
        AppText(stringResource(R.string.scene_media_prompt_layers_desc), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        AppText(stringResource(R.string.scene_media_prompt_budget_desc), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    }
    if (bookUrl != null) {
        SplicedColumnGroup(title = stringResource(R.string.scene_media_character_references_section)) {
            if (state.characterReferences.isEmpty()) {
                AppText(stringResource(R.string.scene_media_character_references_empty), modifier = Modifier.padding(16.dp))
            } else {
                state.characterReferences.forEach { reference ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        reference.avatarUri?.takeIf(String::isNotBlank)?.let { uri ->
                            AsyncImage(
                                model = uri,
                                contentDescription = reference.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(56.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            AppText(reference.name, style = LegadoTheme.typography.titleSmall)
                            reference.animePrototype.takeIf(String::isNotBlank)?.let {
                                AppText(stringResource(R.string.scene_media_character_anime_reference, it))
                            }
                            reference.appearance.takeIf(String::isNotBlank)?.let { AppText(it) }
                            reference.clothing.takeIf(String::isNotBlank)?.let {
                                AppText(stringResource(R.string.scene_media_character_clothing, it))
                            }
                            reference.sceneItemPrompt.takeIf(String::isNotBlank)?.let {
                                AppText(stringResource(R.string.scene_media_character_scene_item, it))
                            }
                        }
                    }
                }
            }
        }
        SplicedColumnGroup(title = stringResource(R.string.scene_media_visual_profiles)) {
            if (state.currentChapterIndex != null) {
                ClickableSettingItem(
                    title = stringResource(if (state.generatingVisualProfiles) R.string.scene_media_generating_visual_profiles
                        else R.string.scene_media_generate_visual_profiles),
                    description = stringResource(R.string.scene_media_generate_visual_profiles_desc),
                    onClick = { if (!state.generatingVisualProfiles) onIntent(SceneMediaIntent.GenerateVisualProfiles) },
                )
                state.visualGenerationResult?.let { updated ->
                    AppText(stringResource(if (updated) R.string.scene_media_visual_profiles_saved
                        else R.string.scene_media_visual_profiles_no_changes), modifier = Modifier.padding(16.dp))
                }
            }
            state.visualProfileError?.let { error ->
                AppText(error, color = LegadoTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            }
            if (state.visualProfiles.isEmpty()) {
                AppText(stringResource(R.string.scene_media_visual_profiles_empty), modifier = Modifier.padding(16.dp))
            }
            state.visualProfiles.forEach { profile ->
                key(profile.id) {
                    SceneMediaPromptField(
                        state, profile.name, profile.prompt, onIntent,
                        description = listOf(
                            if (profile.edited) stringResource(R.string.scene_media_visual_profile_edited)
                            else stringResource(R.string.scene_media_visual_profile_source, profile.chapterIndex + 1),
                            if (profile.assumptions.isNotBlank()) stringResource(R.string.scene_media_visual_assumptions, profile.assumptions) else "",
                        ).filter(String::isNotBlank).joinToString("\n"),
                        titleOnly = true,
                        onReset = if (profile.edited) {
                            { onIntent(SceneMediaIntent.EditVisualProfile(bookUrl, profile.id, null)) }
                        } else null,
                        onSave = { onIntent(SceneMediaIntent.EditVisualProfile(bookUrl, profile.id, it)) },
                        advanced = true,
                        content = {
                            ClickableSettingItem(
                                title = stringResource(R.string.scene_media_visual_profiles),
                                description = profile.observed.take(120),
                                onClick = { selectedProfile = profile.id },
                            )
                            SceneMediaPromptField(
                                state,
                                stringResource(R.string.scene_media_edit_prompt_original),
                                profile.manualPrompt ?: profile.prompt,
                                onIntent,
                                description = stringResource(R.string.scene_media_prompt_edit_desc) + "\n" + stringResource(R.string.scene_media_profile_override_desc),
                                onSave = { onIntent(SceneMediaIntent.EditVisualProfile(bookUrl, profile.id, it)) },
                                advanced = true,
                                onReset = if (profile.manualPrompt != null) {
                                    { onIntent(SceneMediaIntent.EditVisualProfile(bookUrl, profile.id, null)) }
                                } else null,
                            )
                        },
                    )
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
    onPrompt: (String) -> Unit,
    onAppearance: (String?) -> Unit,
    onState: (List<String>) -> Unit,
    onResetState: () -> Unit,
    onReset: () -> Unit,
    onGenerate: () -> Unit,
) {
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
                 AppText(stringResource(R.string.scene_media_visual_profile_race, profile.manualRace ?: profile.race))
                 AppText(stringResource(R.string.scene_media_visual_profile_gender, stringResource(
                     when (profile.gender.lowercase()) {
                         "male" -> R.string.voice_gender_male
                         "female" -> R.string.voice_gender_female
                         else -> R.string.voice_gender_unknown
                     },
                 )))
                 AppText(stringResource(R.string.scene_media_visual_profile_race_help), style = LegadoTheme.typography.bodySmall)
                 SceneMediaProfileEditorField(
                     R.string.scene_media_visual_profile_race,
                     profile.manualRace ?: profile.race,
                     onSave = { value ->
                         state.currentBookUrl?.let { bookUrl ->
                             onIntent(SceneMediaIntent.EditVisualProfileRace(bookUrl, profile.id, value.trim().ifBlank { "unknown" }))
                         }
                     },
                 )
                if (profile.stableAppearance.isNotBlank()) AppText("稳定外观：${profile.stableAppearance}")
                AppText(stringResource(R.string.scene_media_visual_profile_observed, profile.observed))
                AppText(stringResource(R.string.scene_media_visual_profile_evidence, profile.evidence))
                AppText(stringResource(R.string.scene_media_visual_profile_assumptions, profile.assumptions))
                if (profile.timeline.isNotEmpty()) {
                    AppText(stringResource(R.string.scene_media_visual_profile_timeline), style = LegadoTheme.typography.titleSmall)
                    profile.timeline.forEach { entry ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            AppText(stringResource(R.string.scene_media_visual_profile_timeline_chapter, entry.chapter + 1), style = LegadoTheme.typography.labelLarge)
                            if (entry.summary.isNotBlank()) AppText(entry.summary)
                            if (entry.stateChanges.isNotBlank()) AppText("状态变化：${entry.stateChanges}")
                            if (entry.evidence.isNotBlank()) AppText("依据：${entry.evidence}", style = LegadoTheme.typography.bodySmall)
                        }
                    }
                } else {
                    AppText(stringResource(R.string.scene_media_visual_profile_timeline_empty), style = LegadoTheme.typography.bodySmall)
                    ClickableSettingItem(
                        title = stringResource(if (state.generatingVisualProfiles) R.string.scene_media_generating_visual_profiles else R.string.scene_media_generate_visual_profiles),
                        onClick = onGenerate,
                    )
                }
                SceneMediaProfileEditorField(
                    R.string.scene_media_visual_profile_appearance,
                    profile.manualAppearance.orEmpty(),
                    onSave = { onAppearance(it.ifBlank { null }) },
                )
                val stateFields = listOf(
                    R.string.scene_media_state_clothing to profile.currentClothing,
                    R.string.scene_media_state_expression to profile.currentExpression,
                    R.string.scene_media_state_weather to profile.currentWeather,
                    R.string.scene_media_state_lighting to profile.currentLighting,
                    R.string.scene_media_state_item to profile.currentItemState,
                )
                stateFields.forEachIndexed { index, (label, value) ->
                    SceneMediaProfileEditorField(label, value) { updated ->
                        val values = stateFields.map { it.second }.toMutableList().also { it[index] = updated }
                        onState(values)
                    }
                }
                AppText(stringResource(R.string.scene_media_visual_profile_state, profile.currentState))
                ClickableSettingItem(
                    title = stringResource(if (state.generatingVisualProfiles) R.string.scene_media_generating_visual_profiles else R.string.scene_media_update_visual_profile_ai),
                    description = stringResource(R.string.scene_media_generate_visual_profiles_desc),
                    onClick = onGenerate,
                )
                state.visualProfileAiError?.let { AppText(it, color = LegadoTheme.colorScheme.error) }
                state.visualProfileAiProposal?.let { proposal ->
                    AppText("AI 建议：${proposal.stableAppearance.ifBlank { proposal.timelineSummary }}")
                    ClickableSettingItem(title = stringResource(R.string.confirm), onClick = { onIntent(SceneMediaIntent.ConfirmVisualProfileAi) })
                    ClickableSettingItem(title = stringResource(R.string.cancel), onClick = { onIntent(SceneMediaIntent.RejectVisualProfileAi) })
                }
                AppText(stringResource(R.string.scene_media_visual_profile_edit_scope))
                ScenePromptField(
                    title = stringResource(R.string.scene_media_visual_profile_prompt),
                    source = profile.prompt,
                    translation = null,
                    onTranslate = {},
                    onSave = onPrompt,
                    readOnly = false,
                    advanced = false,
                    content = null,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClickableSettingItem(
                        title = stringResource(R.string.scene_media_visual_profile_clear_state),
                        onClick = onResetState,
                    )
                    ClickableSettingItem(
                        title = stringResource(R.string.scene_media_visual_profile_prompt_reset),
                        onClick = onReset,
                    )
                }
            }
        },
    )
}

@Composable
private fun SceneMediaProfileEditorField(
    label: Int,
    initial: String,
    onSave: (String) -> Unit,
) {
    var editing by rememberSaveable(initial) { mutableStateOf(false) }
    val draft = rememberTextFieldState(initialText = initial)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AppText(stringResource(label), style = LegadoTheme.typography.titleSmall)
        if (editing) {
            AppTextField(
                state = draft,
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(label),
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
            AppText(initial.ifBlank { stringResource(R.string.scene_media_prompt_empty) })
            ClickableSettingItem(title = stringResource(R.string.scene_media_prompt_edit_original), onClick = { editing = true })
        }
    }
}

@Composable
private fun SceneMediaPresetSettingsContent(state: SceneMediaUiState, onIntent: (SceneMediaIntent) -> Unit) {
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<SceneMediaPresetEntry?>(null) }
    SplicedColumnGroup(title = stringResource(R.string.scene_media_presets)) {
        ScenePromptField(title = stringResource(R.string.scene_media_selection_rules), source = DEFAULT_SCENE_SELECTION_PROMPT.trim(), translation = null, onTranslate = {}, onSave = {}, readOnly = true)
        ScenePromptField(title = stringResource(R.string.scene_media_composition_rules), source = SCENE_COMPOSITION_RULES.trim(), translation = null, onTranslate = {}, onSave = {}, readOnly = true)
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
        state.settings.presets.forEach { preset ->
            val togglePresetDescription = stringResource(
                R.string.scene_media_toggle_preset,
                preset.name,
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                ClickableSettingItem(
                    title = preset.name.ifBlank { stringResource(R.string.scene_media_edit_prompt) },
                    description = preset.text.take(160),
                    modifier = Modifier.weight(1f),
                    onClick = { editing = preset },
                     trailingContent = {
                         TinySwitch(
                             checked = preset.enabled,
                             onCheckedChange = { onIntent(SceneMediaIntent.TogglePreset(preset.id, it)) },
                             modifier = Modifier.semantics {
                                 contentDescription = togglePresetDescription
                             },
                         )
                     },
                )
                IconButton(onClick = { onIntent(SceneMediaIntent.DeletePreset(preset.id)) }) {
                    AppIcon(AppIcons.Delete, contentDescription = stringResource(R.string.scene_media_delete))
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
            onDismiss = { showAdd = false },
            onSave = { name, text ->
                onIntent(SceneMediaIntent.AddPresetFromDescription(SceneMediaPresetCategory.PROMPT, name, text))
                showAdd = false
            },
            onAi = { name, description ->
                onIntent(SceneMediaIntent.DraftEnglishPreset(SceneMediaPresetCategory.PROMPT, description.ifBlank { name }))
                showAdd = false
            },
        )
    }
    editing?.let { preset ->
        ScenePresetEditorDialog(
            title = preset.name,
            initialName = preset.name,
            initialText = preset.text,
            onDismiss = { editing = null },
            onSave = { name, text ->
                onIntent(SceneMediaIntent.UpdatePreset(preset.copy(name = name, text = text)))
                editing = null
            },
            onAi = { name, description ->
                onIntent(SceneMediaIntent.DraftPresetEdit(preset.id, preset.category, name, description))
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
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
    onAi: (String, String) -> Unit,
) {
    val name = rememberTextFieldState(initialText = initialName)
    val text = rememberTextFieldState(initialText = initialText)
    AppAlertDialog(show = true, title = title, onDismissRequest = onDismiss, confirmText = stringResource(R.string.save), dismissText = stringResource(R.string.cancel), onDismiss = onDismiss, onConfirm = { onSave(name.text.toString(), text.text.toString()) }, content = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTextField(state = name, modifier = Modifier.fillMaxWidth(), label = stringResource(R.string.scene_media_edit_name))
            AppTextField(state = text, modifier = Modifier.fillMaxWidth(), label = stringResource(R.string.scene_media_edit_prompt), lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8))
            SecondaryButton(text = stringResource(R.string.scene_media_draft_english), onClick = { onAi(name.text.toString(), text.text.toString()) })
        }
    })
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
