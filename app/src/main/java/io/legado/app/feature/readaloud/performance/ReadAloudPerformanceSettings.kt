package io.legado.app.feature.readaloud.performance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.legado.app.R
import io.legado.app.data.repository.HttpTtsRepository
import io.legado.app.domain.gateway.CloudTtsEngineGateway
import io.legado.app.domain.gateway.ReadAloudSettingsGateway
import io.legado.app.domain.gateway.SpeechPerformanceStatusGateway
import io.legado.app.domain.model.readaloud.SpeechPerformanceReason
import io.legado.app.domain.model.readaloud.SpeechPerformanceStage
import io.legado.app.domain.model.readaloud.SpeechPerformance
import io.legado.app.domain.model.settings.ReadAloudSettings
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.button.PrimaryButton
import io.legado.app.ui.widget.components.button.SecondaryButton
import io.legado.app.ui.widget.components.settingItem.TinyClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.TinySwitchSettingItem
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.utils.toastOnUi
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

@Stable
data class PerformanceHttpSourceUi(val id: String, val name: String, val permitted: Boolean, val cloud: Boolean = false, val supported: Boolean = true)

@Stable
data class ReadAloudPerformanceUiState(
    val enabled: Boolean = false,
    val prompt: String = SpeechPerformance.defaultPrompt,
    val sources: ImmutableList<PerformanceHttpSourceUi> = persistentListOf(),
    val progressStage: SpeechPerformanceStage = SpeechPerformanceStage.Idle,
    val progressReason: SpeechPerformanceReason = SpeechPerformanceReason.None,
    val progressFromCache: Boolean = false,
    val progressCueIndex: Int = -1,
    val retryKey: String? = null,
)

sealed interface ReadAloudPerformanceIntent {
    data class SetEnabled(val value: Boolean) : ReadAloudPerformanceIntent
    data class SavePrompt(val value: String) : ReadAloudPerformanceIntent
    data object RestorePrompt : ReadAloudPerformanceIntent
    data class PermitHttpSource(val id: String, val value: Boolean, val cloud: Boolean = false) : ReadAloudPerformanceIntent
    data object RefreshSources : ReadAloudPerformanceIntent
    data class Retry(val key: String) : ReadAloudPerformanceIntent
}

sealed interface ReadAloudPerformanceEffect {
    data object SaveFailed : ReadAloudPerformanceEffect
    data object SourcesRefreshFailed : ReadAloudPerformanceEffect
    data object RetryFailed : ReadAloudPerformanceEffect
}

class ReadAloudPerformanceSettingsViewModel(
    private val settings: ReadAloudSettingsGateway,
    private val httpSources: HttpTtsRepository,
    private val cloudEngines: CloudTtsEngineGateway,
    private val performanceStatus: SpeechPerformanceStatusGateway,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ReadAloudPerformanceUiState())
    val uiState = _uiState.asStateFlow()
    private val _effects = MutableSharedFlow<ReadAloudPerformanceEffect>(extraBufferCapacity = 16)
    val effects = _effects.asSharedFlow()

    init {
        viewModelScope.launch {
            performanceStatus.progress.collect { progress ->
                _uiState.update { it.copy(
                    progressStage = progress.stage,
                    progressReason = progress.reason,
                    progressFromCache = progress.fromCache,
                    progressCueIndex = progress.cueIndex,
                    retryKey = progress.retryKey,
                ) }
            }
        }
        viewModelScope.launch {
            settings.settings.collect { current ->
                _uiState.update { it.copy(
                    enabled = current.speechPerformanceEnabled,
                    prompt = current.speechPerformancePrompt.ifBlank { SpeechPerformance.defaultPrompt },
                ) }
                try {
                    refreshSources()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    _effects.tryEmit(ReadAloudPerformanceEffect.SourcesRefreshFailed)
                }
            }
        }
    }

    private suspend fun refreshSources() {
        val current = settings.currentSettings
        val httpPermitted = current.speechPerformanceHttpEngineIds
        val cloudPermitted = current.speechPerformanceCloudEngineIds
        val http = httpSources.getAll().map { source ->
            PerformanceHttpSourceUi(source.id.toString(), "HTTP · ${source.name}", source.id.toString() in httpPermitted)
        }
        val cloud = cloudEngines.getAll().filter { it.enabled }.map { engine ->
            PerformanceHttpSourceUi(engine.id, "云 · ${engine.name}（${engine.provider.storageValue}）", engine.id in cloudPermitted, cloud = true, supported = engine.provider.supportsSpeechPerformanceInstructions(engine.model))
        }
        _uiState.update { it.copy(sources = (http + cloud).toImmutableList()) }
    }

    fun onIntent(intent: ReadAloudPerformanceIntent) {
        viewModelScope.launch {
            try {
                when (intent) {
                    ReadAloudPerformanceIntent.RefreshSources -> refreshSources()
                    is ReadAloudPerformanceIntent.Retry -> performanceStatus.retry(intent.key)
                    else -> settings.update { current -> reducePerformanceSettings(current, intent) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _effects.tryEmit(
                    when (intent) {
                        ReadAloudPerformanceIntent.RefreshSources -> ReadAloudPerformanceEffect.SourcesRefreshFailed
                        is ReadAloudPerformanceIntent.Retry -> ReadAloudPerformanceEffect.RetryFailed
                        else -> ReadAloudPerformanceEffect.SaveFailed
                    },
                )
            }
        }
    }
}

internal fun reducePerformanceSettings(
    current: ReadAloudSettings,
    intent: ReadAloudPerformanceIntent,
): ReadAloudSettings = when (intent) {
    is ReadAloudPerformanceIntent.SetEnabled -> current.copy(speechPerformanceEnabled = intent.value)
    is ReadAloudPerformanceIntent.SavePrompt -> current.copy(speechPerformancePrompt = intent.value)
    ReadAloudPerformanceIntent.RestorePrompt -> current.copy(speechPerformancePrompt = "")
    ReadAloudPerformanceIntent.RefreshSources, is ReadAloudPerformanceIntent.Retry -> current
    is ReadAloudPerformanceIntent.PermitHttpSource -> if (intent.cloud) {
        current.copy(
            speechPerformanceCloudEngineIds = if (intent.value) current.speechPerformanceCloudEngineIds + intent.id
            else current.speechPerformanceCloudEngineIds - intent.id,
        )
    } else current.copy(
        speechPerformanceHttpEngineIds = if (intent.value) current.speechPerformanceHttpEngineIds + intent.id
        else current.speechPerformanceHttpEngineIds - intent.id,
    )
}

/** Shared settings content owns this state on both the reader and the global player host. */
@Composable
fun ReadAloudPerformanceSettingsRoute(
    viewModel: ReadAloudPerformanceSettingsViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            context.toastOnUi(when (effect) {
                ReadAloudPerformanceEffect.SaveFailed -> R.string.save_error
                ReadAloudPerformanceEffect.SourcesRefreshFailed -> R.string.readaloud_performance_sources_refresh_failed
                ReadAloudPerformanceEffect.RetryFailed -> R.string.feature_performance_retry_failed
            })
        }
    }
    ReadAloudPerformanceSettings(state, viewModel::onIntent)
}

@Composable
private fun ReadAloudPerformanceSettings(
    state: ReadAloudPerformanceUiState,
    onIntent: (ReadAloudPerformanceIntent) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    var showSources by rememberSaveable { mutableStateOf(false) }
    Column {
        TinySwitchSettingItem(
            title = stringResource(R.string.feature_readaloud_performance_title),
            description = stringResource(R.string.feature_readaloud_performance_summary),
            checked = state.enabled,
            onCheckedChange = { onIntent(ReadAloudPerformanceIntent.SetEnabled(it)) },
        )
        ReadAloudPerformanceProgress(state)
        state.retryKey?.takeIf { state.progressStage == SpeechPerformanceStage.Fallback }?.let { key ->
            SecondaryButton(
                text = stringResource(R.string.feature_performance_retry),
                onClick = { onIntent(ReadAloudPerformanceIntent.Retry(key)) },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        TinyClickableSettingItem(
            title = stringResource(R.string.feature_readaloud_performance_edit_prompt),
            description = stringResource(R.string.feature_readaloud_performance_prompt_summary),
            onClick = { if (!editing) draft = state.prompt; editing = !editing },
        )
        if (editing) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = stringResource(R.string.feature_readaloud_performance_prompt),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    minLines = 5,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(
                        text = stringResource(R.string.feature_readaloud_performance_restore),
                        onClick = {
                            draft = SpeechPerformance.defaultPrompt
                            onIntent(ReadAloudPerformanceIntent.RestorePrompt)
                        },
                    )
                    PrimaryButton(
                        text = stringResource(R.string.save),
                        onClick = { onIntent(ReadAloudPerformanceIntent.SavePrompt(draft)); editing = false },
                    )
                }
            }
        }
        TinyClickableSettingItem(
            title = stringResource(R.string.feature_readaloud_performance_http_permission),
            description = stringResource(R.string.feature_readaloud_performance_http_summary),
            onClick = {
                if (!showSources) onIntent(ReadAloudPerformanceIntent.RefreshSources)
                showSources = !showSources
            },
        )
        if (showSources) {
            if (state.sources.isEmpty()) {
                AppText(
                    text = stringResource(R.string.feature_readaloud_performance_http_empty),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            state.sources.forEach { source ->
                TinySwitchSettingItem(
                    title = source.name,
                    description = stringResource(R.string.feature_readaloud_performance_http_consent),
                    enabled = source.supported,
                    checked = source.permitted,
                    onCheckedChange = {
                        onIntent(ReadAloudPerformanceIntent.PermitHttpSource(source.id, it, source.cloud))
                    },
                )
            }
        }
    }
}
