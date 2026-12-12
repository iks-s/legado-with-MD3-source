package io.legado.app.ui.config.ai.prompt

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.R
import io.legado.app.domain.gateway.AiProfileGateway
import io.legado.app.domain.gateway.AiPromptPresetGateway
import io.legado.app.domain.gateway.AiTextGateway
import io.legado.app.help.readaloud.cast.AiCastPresetStore
import io.legado.app.domain.model.AiGenerateRequest
import io.legado.app.domain.model.AiMessage
import io.legado.app.domain.model.AiPromptTemplate
import io.legado.app.domain.model.AiTaskType
import io.legado.app.domain.model.TranslationConstants
import io.legado.app.utils.toastOnUi
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import splitties.init.appCtx

class AiPromptConfigViewModel(
    private val aiProfileGateway: AiProfileGateway,
    private val aiPromptPresetGateway: AiPromptPresetGateway,
    private val aiTextGateway: AiTextGateway,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AiPromptConfigUiState())
    val uiState = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<AiPromptConfigEffect>(extraBufferCapacity = 16)
    val effects = _effects.asSharedFlow()

    private data class TaskPromptMeta(
        val taskType: String,
        val nameResId: Int,
        val descResId: Int,
        val defaultPromptResId: Int? = null
    )

    private val taskPromptMetas = listOf(
        TaskPromptMeta(
            taskType = AiTaskType.CHAT,
            nameResId = R.string.ai_prompt_task_chat,
            descResId = R.string.ai_prompt_task_chat_desc
        ),
        TaskPromptMeta(
            taskType = AiTaskType.TRANSLATE_CHAPTER,
            nameResId = R.string.ai_prompt_task_translate,
            descResId = R.string.ai_prompt_task_translate_desc,
            defaultPromptResId = R.string.ai_prompt_source_translate
        ),
        TaskPromptMeta(
            taskType = AiTaskType.SUMMARIZE_CHAPTER,
            nameResId = R.string.ai_prompt_task_summary,
            descResId = R.string.ai_prompt_task_summary_desc,
            defaultPromptResId = R.string.ai_prompt_source_summary
        ),
        TaskPromptMeta(
            taskType = AiTaskType.CLEAN_SELECTION,
            nameResId = R.string.ai_prompt_task_clean,
            descResId = R.string.ai_prompt_task_clean_desc,
            defaultPromptResId = R.string.ai_prompt_source_clean
        ),
        TaskPromptMeta(
            taskType = AiTaskType.TEXT_FACTORY,
            nameResId = R.string.ai_prompt_task_text_factory,
            descResId = R.string.ai_prompt_task_text_factory_desc,
            defaultPromptResId = R.string.ai_prompt_source_text_factory
        ),
        TaskPromptMeta(
            taskType = AiTaskType.ANALYZE_SPEECH,
            nameResId = R.string.ai_prompt_task_analyze_speech,
            descResId = R.string.ai_prompt_task_analyze_speech_desc,
            defaultPromptResId = R.string.ai_prompt_source_analyze_speech
        ),
        TaskPromptMeta(
            taskType = AiTaskType.IDENTIFY_CHARACTERS,
            nameResId = R.string.ai_prompt_task_identify_characters,
            descResId = R.string.ai_prompt_task_identify_characters_desc,
            defaultPromptResId = R.string.ai_prompt_source_identify_characters
        ),
        TaskPromptMeta(
            taskType = AiTaskType.BOOKSHELF_AUTO_GROUP,
            nameResId = R.string.ai_prompt_task_bookshelf_auto_group,
            descResId = R.string.ai_prompt_task_bookshelf_auto_group_desc,
            defaultPromptResId = R.string.ai_prompt_source_bookshelf_auto_group
        )
    )

    private fun resolveDefaultPrompt(meta: TaskPromptMeta): String {
        return meta.defaultPromptResId?.let { appCtx.getString(it) } ?: AiPromptTemplate.DEFAULT_CHAT
    }

    init {
        viewModelScope.launch {
            val items = taskPromptMetas.map { meta ->
                val config =
                    runCatching { aiProfileGateway.getTaskPreset(meta.taskType) }.getOrNull()
                val defaultPrompt = resolveDefaultPrompt(meta)
                AiPromptTaskItem(
                    taskType = meta.taskType,
                    nameResId = meta.nameResId,
                    descResId = meta.descResId,
                    defaultPrompt = defaultPrompt,
                    currentPrompt = if (meta.taskType == AiTaskType.CHAT) {
                        AiPromptTemplate.resolveChat(config?.promptTemplate)
                    } else {
                        config?.promptTemplate ?: defaultPrompt
                    }
                )
            }
            _uiState.update {
                it.copy(loading = false, items = items.toImmutableList())
            }
        }
    }

    fun onIntent(intent: AiPromptConfigIntent) {
        when (intent) {
            is AiPromptConfigIntent.OpenPromptDialog -> {
                _uiState.update {
                    it.copy(
                        activeDialog = AiPromptConfigDialog.EditPrompt(
                            intent.taskType,
                            intent.currentPrompt,
                            translating = true,
                        )
                    )
                }
                translatePrompt(intent.taskType)
            }

            is AiPromptConfigIntent.UpdateDialogPrompt -> {
                val dialog =
                    _uiState.value.activeDialog as? AiPromptConfigDialog.EditPrompt ?: return
                _uiState.update {
                    it.copy(activeDialog = dialog.copy(currentPrompt = intent.prompt, chineseTranslation = ""))
                }
            }

            is AiPromptConfigIntent.UpdateAiInstruction -> {
                val dialog = _uiState.value.activeDialog as? AiPromptConfigDialog.EditPrompt ?: return
                _uiState.update { it.copy(activeDialog = dialog.copy(aiInstruction = intent.instruction)) }
            }

            is AiPromptConfigIntent.RefinePromptWithAi -> refinePrompt(intent.taskType)
            is AiPromptConfigIntent.TranslatePromptForDisplay -> translatePrompt(intent.taskType)
            is AiPromptConfigIntent.ToggleBatchSelection -> toggleBatchSelection(intent.taskType)
            is AiPromptConfigIntent.OpenBatchRefineDialog -> {
                if (_uiState.value.items.any { it.selectedForBatch }) {
                    _uiState.update { it.copy(activeDialog = AiPromptConfigDialog.BatchRefine()) }
                } else {
                    _effects.tryEmit(AiPromptConfigEffect.ShowMessage(appCtx.getString(R.string.ai_prompt_batch_select_first)))
                }
            }
            is AiPromptConfigIntent.UpdateBatchInstruction -> {
                val dialog = _uiState.value.activeDialog as? AiPromptConfigDialog.BatchRefine ?: return
                _uiState.update { it.copy(activeDialog = dialog.copy(instruction = intent.instruction)) }
            }
            is AiPromptConfigIntent.RunBatchRefine -> refineSelectedPrompts()

            is AiPromptConfigIntent.CloseDialog -> {
                _uiState.update { it.copy(activeDialog = null) }
            }

            is AiPromptConfigIntent.SavePrompt -> savePrompt(intent.taskType, intent.prompt)
            is AiPromptConfigIntent.ResetPrompt -> resetPrompt(intent.taskType)
            is AiPromptConfigIntent.OpenRestoreAllDialog -> {
                _uiState.update { it.copy(activeDialog = AiPromptConfigDialog.RestoreAllConfirm) }
            }

            is AiPromptConfigIntent.RestoreAllDefaults -> restoreAllDefaults()
        }
    }

    private fun toggleBatchSelection(taskType: String) {
        _uiState.update { state ->
            state.copy(items = state.items.map { item ->
                if (item.taskType == taskType) item.copy(selectedForBatch = !item.selectedForBatch) else item
            }.toImmutableList())
        }
    }

    private fun refineSelectedPrompts() {
        val dialog = _uiState.value.activeDialog as? AiPromptConfigDialog.BatchRefine ?: return
        val instruction = dialog.instruction.trim()
        val selected = _uiState.value.items.filter { it.selectedForBatch }
        if (dialog.running || instruction.isBlank() || selected.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(activeDialog = dialog.copy(running = true)) }
            try {
                val model = aiProfileGateway.getTaskPreset(AiTaskType.CHAT)?.model
                    ?: error(appCtx.getString(R.string.ai_prompt_no_text_model))
                val promptContext = loadPromptContext()
                selected.forEach { item ->
                    val response = aiTextGateway.generate(
                        AiGenerateRequest(
                            model = model,
                            messages = listOf(
                                AiMessage(
                                    role = "system",
                                    content = "You revise English system prompts. Preserve output formats, JSON schemas, placeholders, safety constraints, and task intent. Return only the revised English prompt.",
                                ),
                                AiMessage(
                                    role = "user",
                                    content = "Task: ${item.taskType}\nUser request: $instruction\nCurrent saved English prompt:\n${item.currentPrompt}\n\nOther enabled prompt presets and defaults for consistency:\n$promptContext",
                                ),
                            ),
                            params = model.defaultParams.copy(maxOutputTokens = 1800),
                            timeoutMillis = 60_000,
                        ),
                    ).getOrThrow().text.trim().take(12_000)
                    require(response.isNotBlank()) { "AI returned an empty prompt" }
                    val existing = aiProfileGateway.getTaskPreset(item.taskType)
                    aiProfileGateway.saveTaskPreset(
                        taskType = item.taskType,
                        promptTemplate = response,
                        temperature = existing?.params?.temperature ?: TranslationConstants.DEFAULT_TEMPERATURE,
                        maxOutputTokens = existing?.params?.maxOutputTokens ?: 0,
                    )
                    _uiState.update { state ->
                        state.copy(items = state.items.map { current ->
                            if (current.taskType == item.taskType) current.copy(currentPrompt = response, selectedForBatch = false) else current
                        }.toImmutableList())
                    }
                }
                _uiState.update { it.copy(activeDialog = null) }
                _effects.tryEmit(AiPromptConfigEffect.ShowMessage(appCtx.getString(R.string.ai_prompt_batch_saved)))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _uiState.update { it.copy(activeDialog = AiPromptConfigDialog.BatchRefine(instruction = instruction)) }
                _effects.tryEmit(AiPromptConfigEffect.ShowMessage(error.message ?: appCtx.getString(R.string.ai_config_save_failed)))
            }
        }
    }

    /** 读取可用于提示词一致性调整的文本上下文，不读取 API 密钥或书籍正文。 */
    private suspend fun loadPromptContext(): String = withContext(Dispatchers.IO) {
        val providers = aiProfileGateway.observeProviders().first().map { provider ->
            "[AI provider profile name=${provider.name}, protocol=${provider.protocol}, baseUrl=${provider.baseUrl}]"
        }
        val models = aiProfileGateway.observeModels().first().map { model ->
            "[AI model profile name=${model.displayName}, modelId=${model.modelId}, capabilities=${model.capabilities}]"
        }
        val taskPresets = aiProfileGateway.observePresets().first()
            .mapNotNull { preset ->
                preset.promptTemplate.trim().takeIf { it.isNotEmpty() }?.let { prompt ->
                    "[AI task=${preset.taskType}, name=${preset.name}]\n$prompt"
                }
            }
        val editablePresets = aiPromptPresetGateway.getAllEnabled().map { preset ->
            "[Prompt preset task=${preset.taskType}, name=${preset.name}]\n${preset.instruction.trim()}"
        }
        val readAloudAndWorldBookDefaults = buildList {
            add("[Read-aloud/world-book prompt presets]")
            addAll(AiCastPresetStore.loadPresets().map { "${it.name}:\n${it.instruction}" })
            addAll(AiCastPresetStore.loadFixedSlots().map { "${it.name}:\n${it.instruction}" })
            add("角色设定：${AiCastPresetStore.roleSetting()}")
            add("说话人判断规则：${AiCastPresetStore.judgmentRules()}")
            add("角色输出格式：${AiCastPresetStore.contract()}")
            add("场景/世界书提示词：${AiCastPresetStore.scenePrompt()}")
        }
        (providers + models + taskPresets + editablePresets + readAloudAndWorldBookDefaults)
            .joinToString("\n\n")
            .take(40_000)
    }

    private fun translatePrompt(taskType: String) {
        val dialog = _uiState.value.activeDialog as? AiPromptConfigDialog.EditPrompt ?: return
        if (dialog.taskType != taskType) return
        viewModelScope.launch {
            try {
                val model = aiProfileGateway.getTaskPreset(AiTaskType.CHAT)?.model
                    ?: error(appCtx.getString(R.string.ai_prompt_no_text_model))
                val translated = aiTextGateway.generate(
                    AiGenerateRequest(
                        model = model,
                        messages = listOf(
                            AiMessage("system", "Translate the supplied English system prompt into clear Simplified Chinese for display only. Preserve placeholders, JSON keys, examples, and structure. Return only the translation; the English source remains authoritative."),
                            AiMessage("user", dialog.currentPrompt),
                        ),
                        params = model.defaultParams.copy(maxOutputTokens = 1800),
                        timeoutMillis = 60_000,
                    ),
                ).getOrThrow().text.trim().take(12_000)
                _uiState.update { current ->
                    val active = current.activeDialog as? AiPromptConfigDialog.EditPrompt
                    if (active?.taskType == taskType) current.copy(
                        activeDialog = active.copy(
                            chineseTranslation = if (active.currentPrompt == dialog.currentPrompt) translated else active.chineseTranslation,
                            translating = false,
                        ),
                    ) else current
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _uiState.update { current ->
                    val active = current.activeDialog as? AiPromptConfigDialog.EditPrompt
                    if (active?.taskType == taskType) current.copy(activeDialog = active.copy(translating = false)) else current
                }
                _effects.tryEmit(AiPromptConfigEffect.ShowMessage(error.message ?: appCtx.getString(R.string.ai_config_save_failed)))
            }
        }
    }

    private fun refinePrompt(taskType: String) {
        val dialog = _uiState.value.activeDialog as? AiPromptConfigDialog.EditPrompt ?: return
        val instruction = dialog.aiInstruction.trim()
        if (dialog.refining || instruction.isBlank()) return
        viewModelScope.launch {
            _uiState.update { current ->
                val active = current.activeDialog as? AiPromptConfigDialog.EditPrompt
                if (active?.taskType == taskType) current.copy(activeDialog = active.copy(refining = true)) else current
            }
            try {
                val model = aiProfileGateway.getTaskPreset(AiTaskType.CHAT)?.model
                    ?: error(appCtx.getString(R.string.ai_prompt_no_text_model))
                val promptContext = loadPromptContext()
                val response = aiTextGateway.generate(
                    AiGenerateRequest(
                        model = model,
                        messages = listOf(
                            AiMessage(
                                role = "system",
                                content = "You revise English system prompts. Preserve all required output formats, JSON schemas, placeholders, safety constraints, and task intent. Return only the revised English prompt, with no Markdown or commentary.",
                            ),
                            AiMessage(
                                role = "user",
                                content = "Task: $taskType\\nUser request: $instruction\\nCurrent saved English prompt:\\n${dialog.currentPrompt}\\n\\nOther enabled prompt presets and defaults for consistency:\\n$promptContext",
                            ),
                        ),
                        params = model.defaultParams.copy(maxOutputTokens = 1800),
                        timeoutMillis = 60_000,
                    ),
                ).getOrThrow().text.trim().take(12_000)
                require(response.isNotBlank()) { "AI returned an empty prompt" }
                _uiState.update { current ->
                    val active = current.activeDialog as? AiPromptConfigDialog.EditPrompt
                    if (active?.taskType == taskType) current.copy(
                        activeDialog = active.copy(
                            currentPrompt = response,
                            aiInstruction = "",
                            chineseTranslation = "",
                            translating = true,
                            refining = false,
                        ),
                    ) else current
                }
                translatePrompt(taskType)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _uiState.update { current ->
                    val active = current.activeDialog as? AiPromptConfigDialog.EditPrompt
                    if (active?.taskType == taskType) current.copy(activeDialog = active.copy(refining = false)) else current
                }
                _effects.tryEmit(AiPromptConfigEffect.ShowMessage(error.message ?: appCtx.getString(R.string.ai_config_save_failed)))
            }
        }
    }

    private fun savePrompt(taskType: String, prompt: String) {
        viewModelScope.launch {
            runCatching {
                val existingConfig = aiProfileGateway.getTaskPreset(taskType)
                val savedConfig = aiProfileGateway.saveTaskPreset(
                    taskType = taskType,
                    promptTemplate = prompt,
                    temperature = existingConfig?.params?.temperature
                        ?: TranslationConstants.DEFAULT_TEMPERATURE,
                    maxOutputTokens = existingConfig?.params?.maxOutputTokens ?: 0
                )
                val currentPrompt = if (taskType == AiTaskType.CHAT) savedConfig.promptTemplate else prompt
                _uiState.update { current ->
                    current.copy(
                        items = current.items.map {
                            if (it.taskType == taskType) it.copy(currentPrompt = currentPrompt) else it
                        }.toImmutableList(),
                        activeDialog = null
                    )
                }
            }.onSuccess {
                appCtx.toastOnUi(R.string.ai_config_saved_success)
            }.onFailure { error ->
                _effects.tryEmit(
                    AiPromptConfigEffect.ShowMessage(
                        error.message ?: appCtx.getString(R.string.ai_config_save_failed)
                    )
                )
            }
        }
    }

    private fun resetPrompt(taskType: String) {
        val meta = taskPromptMetas.find { it.taskType == taskType } ?: return
        val defaultPrompt = resolveDefaultPrompt(meta)
        viewModelScope.launch {
            runCatching {
                val existingConfig = aiProfileGateway.getTaskPreset(taskType)
                aiProfileGateway.saveTaskPreset(
                    taskType = taskType,
                    promptTemplate = defaultPrompt,
                    temperature = existingConfig?.params?.temperature
                        ?: TranslationConstants.DEFAULT_TEMPERATURE,
                    maxOutputTokens = existingConfig?.params?.maxOutputTokens ?: 0
                )
                _uiState.update { current ->
                    current.copy(
                        items = current.items.map {
                            if (it.taskType == taskType) it.copy(currentPrompt = defaultPrompt) else it
                        }.toImmutableList()
                    )
                }
            }.onSuccess {
                _effects.tryEmit(AiPromptConfigEffect.ShowMessage(appCtx.getString(R.string.ai_prompt_reset_success)))
            }.onFailure { error ->
                _effects.tryEmit(
                    AiPromptConfigEffect.ShowMessage(
                        error.message ?: appCtx.getString(R.string.ai_config_save_failed)
                    )
                )
            }
        }
    }

    private fun restoreAllDefaults() {
        viewModelScope.launch {
            var allSuccess = true
            for (meta in taskPromptMetas) {
                runCatching {
                    val defaultPrompt = resolveDefaultPrompt(meta)
                    val existingConfig = aiProfileGateway.getTaskPreset(meta.taskType)
                    aiProfileGateway.saveTaskPreset(
                        taskType = meta.taskType,
                        promptTemplate = defaultPrompt,
                        temperature = existingConfig?.params?.temperature
                            ?: TranslationConstants.DEFAULT_TEMPERATURE,
                        maxOutputTokens = existingConfig?.params?.maxOutputTokens ?: 0
                    )
                }.onFailure {
                    allSuccess = false
                }
            }
            _uiState.update { current ->
                current.copy(
                    items = taskPromptMetas.map { meta ->
                        val defaultPrompt = resolveDefaultPrompt(meta)
                        AiPromptTaskItem(
                            taskType = meta.taskType,
                            nameResId = meta.nameResId,
                            descResId = meta.descResId,
                            defaultPrompt = defaultPrompt,
                            currentPrompt = defaultPrompt
                        )
                    }.toImmutableList(),
                    activeDialog = null
                )
            }
            if (allSuccess) {
                _effects.tryEmit(AiPromptConfigEffect.ShowMessage(appCtx.getString(R.string.ai_prompt_restored_all)))
            } else {
                _effects.tryEmit(AiPromptConfigEffect.ShowMessage(appCtx.getString(R.string.ai_config_save_failed)))
            }
        }
    }
}
