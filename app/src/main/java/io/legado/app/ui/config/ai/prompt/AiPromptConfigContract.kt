package io.legado.app.ui.config.ai.prompt

import androidx.compose.runtime.Stable
import io.legado.app.domain.model.AiPromptTemplate
import io.legado.app.domain.model.AiTaskType
import io.legado.app.domain.model.TranslationConstants
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

@Stable
data class AiPromptTaskItem(
    val taskType: String,
    val nameResId: Int,
    val descResId: Int,
    val defaultPrompt: String,
    val currentPrompt: String,
    val selectedForBatch: Boolean = false,
)

@Stable
data class AiPromptConfigUiState(
    val loading: Boolean = true,
    val items: ImmutableList<AiPromptTaskItem> = persistentListOf(),
    val activeDialog: AiPromptConfigDialog? = null
)

@Stable
sealed interface AiPromptConfigDialog {
    data class BatchRefine(
        val instruction: String = "",
        val running: Boolean = false,
    ) : AiPromptConfigDialog

    data class EditPrompt(
        val taskType: String,
        val currentPrompt: String,
        val aiInstruction: String = "",
        val chineseTranslation: String = "",
        val translating: Boolean = false,
        val refining: Boolean = false,
    ) : AiPromptConfigDialog
    data object RestoreAllConfirm : AiPromptConfigDialog
}

sealed interface AiPromptConfigIntent {
    data class OpenPromptDialog(val taskType: String, val currentPrompt: String) :
        AiPromptConfigIntent

    data class UpdateDialogPrompt(val prompt: String) : AiPromptConfigIntent
    data class UpdateAiInstruction(val instruction: String) : AiPromptConfigIntent
    data class RefinePromptWithAi(val taskType: String) : AiPromptConfigIntent
    data class TranslatePromptForDisplay(val taskType: String) : AiPromptConfigIntent
    data class ToggleBatchSelection(val taskType: String) : AiPromptConfigIntent
    data object OpenBatchRefineDialog : AiPromptConfigIntent
    data class UpdateBatchInstruction(val instruction: String) : AiPromptConfigIntent
    data object RunBatchRefine : AiPromptConfigIntent
    data object CloseDialog : AiPromptConfigIntent
    data class SavePrompt(val taskType: String, val prompt: String) : AiPromptConfigIntent
    data class ResetPrompt(val taskType: String) : AiPromptConfigIntent
    data object OpenRestoreAllDialog : AiPromptConfigIntent
    data object RestoreAllDefaults : AiPromptConfigIntent
}

sealed interface AiPromptConfigEffect {
    data class ShowMessage(val message: String) : AiPromptConfigEffect
}
