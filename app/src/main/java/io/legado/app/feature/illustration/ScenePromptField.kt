package io.legado.app.feature.illustration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.button.SecondaryButton
import io.legado.app.ui.widget.components.text.AppText

/** Expansion is presentation state; the saved source and its optional translation remain separate. */
@Composable
internal fun ScenePromptField(
    title: String,
    source: String,
    translation: String?,
    onTranslate: () -> Unit,
    onSave: (String) -> Unit,
    description: String? = null,
    translationEnabled: Boolean = true,
    translating: Boolean = false,
    editEnabled: Boolean = true,
    titleOnly: Boolean = false,
    directEdit: Boolean = false,
    readOnly: Boolean = false,
    onReset: (() -> Unit)? = null,
    advanced: Boolean = false,
    content: (@Composable () -> Unit)? = null,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val expansionState = stringResource(
        if (expanded) R.string.scene_media_prompt_expanded else R.string.scene_media_prompt_collapsed,
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton(
            text = if (titleOnly || directEdit) title else stringResource(
                if (expanded) R.string.scene_media_prompt_field_hide else R.string.scene_media_prompt_field_show,
                title,
            ),
            modifier = Modifier.semantics { stateDescription = expansionState },
            onClick = {
                when {
                    directEdit -> editing = true
                    else -> expanded = !expanded
                }
            },
        )
        if (expanded) {
            description?.let { AppText(it, style = LegadoTheme.typography.bodySmall) }
            AppText(stringResource(R.string.scene_media_prompt_original), style = LegadoTheme.typography.titleSmall)
            SelectionContainer {
                AppText(source.ifEmpty { stringResource(R.string.scene_media_prompt_empty) })
            }
            if (source.isNotBlank()) SecondaryButton(
                text = stringResource(R.string.copy_text),
                onClick = { clipboard.setText(AnnotatedString(source)) },
            )
            if (!readOnly) {
                AppText(
                    text = when {
                        translating -> stringResource(R.string.scene_media_prompt_translation_loading)
                        translation != null -> translation
                        else -> stringResource(R.string.scene_media_prompt_untranslated)
                    },
                    style = LegadoTheme.typography.bodySmall,
                )
                if (!translation.isNullOrBlank()) SecondaryButton(
                    text = stringResource(R.string.copy_text),
                    onClick = { clipboard.setText(AnnotatedString(translation)) },
                )
            }
            if (!readOnly && !directEdit) SecondaryButton(
                text = stringResource(R.string.scene_media_translate_prompt),
                enabled = translationEnabled && source.isNotBlank() && !translating,
                onClick = onTranslate,
            )
            if (onReset != null) SecondaryButton(
                text = stringResource(R.string.scene_media_visual_profile_reset),
                onClick = onReset,
            )
            if (!readOnly && !directEdit) SecondaryButton(
                text = stringResource(R.string.scene_media_edit_prompt_original),
                enabled = editEnabled,
                onClick = { editing = true },
            )
            if (advanced) content?.invoke()
        }
    }
    if (editing) {
        val draft = rememberTextFieldState(initialText = source)
        AppAlertDialog(
            show = true,
            title = title,
            onDismissRequest = { editing = false },
            confirmText = stringResource(R.string.save),
            confirmEnabled = editEnabled,
            dismissText = stringResource(R.string.cancel),
            onDismiss = { editing = false },
            onConfirm = {
                onSave(draft.text.toString())
                editing = false
            },
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppText(stringResource(R.string.scene_media_prompt_edit_desc), style = LegadoTheme.typography.bodySmall)
                    AppTextField(
                        state = draft,
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.scene_media_prompt_original),
                        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8),
                    )
                    SecondaryButton(
                        text = stringResource(R.string.scene_media_clear_prompt),
                        onClick = { draft.edit { replace(0, length, "") } },
                    )
                }
            },
        )
    }
}

internal val SceneMediaUiState.canTranslatePrompts: Boolean
    get() = !busy && !translatingPrompts && !generatingVisualProfiles && !worldStyleGenerating && !imageTestRunning

@Composable
internal fun SceneMediaPromptField(
    state: SceneMediaUiState,
    title: String,
    source: String,
    onIntent: (SceneMediaIntent) -> Unit,
    onSave: (String) -> Unit,
    description: String? = null,
    editEnabled: Boolean = true,
    titleOnly: Boolean = false,
    directEdit: Boolean = false,
    readOnly: Boolean = false,
    onReset: (() -> Unit)? = null,
    advanced: Boolean = false,
    content: (@Composable () -> Unit)? = null,
) {
    ScenePromptField(
        title = title,
        source = source,
        translation = state.promptTranslations[source],
        description = description,
        translating = state.translatingPrompt == source && state.translatingPrompts,
        translationEnabled = state.canTranslatePrompts,
        editEnabled = editEnabled,
        titleOnly = titleOnly,
        directEdit = directEdit,
        readOnly = readOnly,
        onReset = onReset,
        advanced = advanced,
        content = content,
        onTranslate = { onIntent(SceneMediaIntent.TranslatePrompt(source)) },
        onSave = onSave,
    )
}
