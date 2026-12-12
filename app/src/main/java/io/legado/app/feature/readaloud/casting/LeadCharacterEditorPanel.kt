package io.legado.app.feature.readaloud.casting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.ui.widget.components.CastFieldSpec
import io.legado.app.ui.widget.components.CastFieldStack
import io.legado.app.ui.widget.components.CastOption
import io.legado.app.ui.widget.components.button.PrimaryButton
import io.legado.app.ui.widget.components.button.SecondaryButton
import io.legado.app.ui.widget.components.text.AppText
import kotlinx.collections.immutable.ImmutableList

@Stable
data class LeadCharacterOptionUi(val id: String, val name: String)

/** A draft edits an existing identity until the user explicitly chooses to create another person. */
@Composable
fun LeadCharacterEditorPanel(
    characterId: String?,
    name: String,
    options: ImmutableList<LeadCharacterOptionUi>,
    saving: Boolean,
    onSave: (String?, String) -> Unit,
) {
    var selectedId by rememberSaveable(characterId, name) { mutableStateOf(characterId) }
    var draft by rememberSaveable(characterId, name) { mutableStateOf(name) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppText(stringResource(R.string.feature_readaloud_lead_name_summary))
        CastFieldStack(specs = listOf(
            CastFieldSpec(
                id = "lead_character",
                label = stringResource(R.string.feature_readaloud_lead_name),
                value = draft,
                options = options.map { CastOption(it.id, it.name) },
                expanded = expanded,
                onValueChange = { draft = it },
                onSelected = { selectedId = it.key; draft = it.label },
                onExpand = { expanded = it },
            ),
        ))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(
                text = stringResource(R.string.feature_readaloud_lead_new_character),
                enabled = !saving,
                onClick = { selectedId = null; draft = "" },
            )
            PrimaryButton(
                text = stringResource(R.string.feature_readaloud_lead_save_name),
                enabled = !saving && draft.isNotBlank(),
                onClick = { onSave(selectedId, draft) },
            )
        }
    }
}
