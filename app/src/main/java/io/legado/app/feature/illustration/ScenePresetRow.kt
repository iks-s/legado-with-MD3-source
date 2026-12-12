package io.legado.app.feature.illustration

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.icon.AppIcons
import io.legado.app.ui.widget.components.text.AppText

@Composable
internal fun ScenePresetRow(
    name: String,
    subtitle: String,
    enabled: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onTranslate: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClick = onEdit).padding(8.dp)) {
            AppText(name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = LegadoTheme.typography.titleSmall)
            AppText(subtitle, style = LegadoTheme.typography.bodySmall, color = LegadoTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onEdit) {
            AppIcon(AppIcons.Edit, stringResource(R.string.scene_media_edit_preset) + ": " + name)
        }
        IconButton(onClick = onDelete) {
            AppIcon(AppIcons.Delete, stringResource(R.string.scene_media_delete) + ": " + name)
        }
        IconButton(onClick = onTranslate) {
            AppIcon(AppIcons.Replay, stringResource(R.string.scene_media_translate_prompt) + ": " + name)
        }
        Switch(
            checked = enabled,
            onCheckedChange = onToggle,
            modifier = Modifier.widthIn(min = 48.dp).semantics { contentDescription = name },
        )
    }
}
