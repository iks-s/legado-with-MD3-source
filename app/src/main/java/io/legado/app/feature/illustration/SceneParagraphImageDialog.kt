package io.legado.app.feature.illustration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.domain.model.SceneMediaPresetEntry
import io.legado.app.domain.model.SceneMediaPromptTarget
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenu
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenuItem
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.text.AppText
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

@Composable
fun SceneParagraphImageDialog(
    presets: ImmutableList<SceneMediaPresetEntry>,
    onDismiss: () -> Unit,
    onGenerate: (ImmutableList<SceneMediaPresetEntry>, String) -> Unit,
    regeneration: Boolean = false,
) {
    var selectedIds by rememberSaveable { mutableStateOf(presets.filter { it.enabled }.map { it.id }) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val note = rememberTextFieldState()
    AppAlertDialog(
        show = true,
        title = stringResource(if (regeneration) R.string.scene_media_regenerate_image else R.string.scene_media_manual_presets),
        onDismissRequest = onDismiss,
        dismissText = stringResource(R.string.cancel),
        onDismiss = onDismiss,
        confirmText = stringResource(R.string.scene_media_manual_generate),
        confirmEnabled = presets.isNotEmpty() && selectedIds.any { id -> presets.any { it.id == id && it.enabled } },
        onConfirm = { onGenerate(presets.filter { it.id in selectedIds }.toImmutableList(), note.text.toString()) },
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppText(stringResource(R.string.scene_media_manual_presets_desc))
                if (presets.isEmpty()) AppText(stringResource(R.string.scene_media_manual_empty))
                else Box(Modifier.fillMaxWidth()) {
                    ClickableSettingItem(
                        title = stringResource(R.string.scene_media_choose_presets, selectedIds.size),
                        description = presets.filter { it.id in selectedIds }.joinToString { it.name }
                            .ifBlank { stringResource(R.string.scene_media_no_presets_selected) },
                        onClick = { expanded = true },
                    )
                    RoundDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        modifier = Modifier.heightIn(max = 280.dp),
                    ) {
                        presets.forEach { preset -> key(preset.id) {
                            val selected = preset.id in selectedIds
                            val target = stringResource(when (preset.target) {
                                SceneMediaPromptTarget.ALL -> R.string.scene_media_target_all
                                SceneMediaPromptTarget.MALE -> R.string.scene_media_target_male
                                SceneMediaPromptTarget.FEMALE -> R.string.scene_media_target_female
                            })
                            RoundDropdownMenuItem(
                                text = stringResource(R.string.scene_media_preset_option,
                                    preset.name.ifBlank { stringResource(R.string.scene_media_edit_prompt) }, target),
                                isSelected = selected,
                                modifier = Modifier.semantics {
                                    role = Role.Checkbox
                                    toggleableState = ToggleableState(selected)
                                },
                                onClick = {
                                    selectedIds = if (selected) selectedIds - preset.id else (selectedIds + preset.id).distinct()
                                },
                            )
                        } }
                        RoundDropdownMenuItem(text = stringResource(R.string.scene_media_finish_selection), onClick = { expanded = false })
                    }
                }
                if (regeneration) AppTextField(
                    state = note,
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.scene_media_revision_note),
                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 4),
                )
            }
        },
    )
}
