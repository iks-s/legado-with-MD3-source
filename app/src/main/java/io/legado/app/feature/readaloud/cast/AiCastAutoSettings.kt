package io.legado.app.feature.readaloud.cast

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.legado.app.R
import io.legado.app.help.readaloud.cast.AiCastAutoStore
import io.legado.app.ui.widget.components.settingItem.TinySliderSettingItem
import io.legado.app.ui.widget.components.settingItem.TinySwitchSettingItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Stable
data class AiCastAutoUiState(val enabled: Boolean = false, val readingEnabled: Boolean = false, val aheadChapters: Int = 5, val assignBgm: Boolean = false)

sealed interface AiCastAutoIntent {
    data class SetEnabled(val enabled: Boolean) : AiCastAutoIntent
    data class SetReadingEnabled(val enabled: Boolean) : AiCastAutoIntent
    data class SetAheadChapters(val count: Int) : AiCastAutoIntent
    data class SetAssignBgm(val enabled: Boolean) : AiCastAutoIntent
}

class AiCastAutoSettingsViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(AiCastAutoStore.settings.value.let {
        AiCastAutoUiState(it.enabled, it.readingEnabled, it.aheadChapters, it.assignBgm)
    })
    val uiState = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            AiCastAutoStore.settings.collect {
                _uiState.value = AiCastAutoUiState(it.enabled, it.readingEnabled, it.aheadChapters, it.assignBgm)
            }
        }
    }

    fun onIntent(intent: AiCastAutoIntent) {
        when (intent) {
            is AiCastAutoIntent.SetEnabled -> AiCastAutoStore.update { it.copy(enabled = intent.enabled) }
            is AiCastAutoIntent.SetReadingEnabled -> AiCastAutoStore.update { it.copy(readingEnabled = intent.enabled) }
            is AiCastAutoIntent.SetAheadChapters -> AiCastAutoStore.update { it.copy(aheadChapters = intent.count) }
            is AiCastAutoIntent.SetAssignBgm -> AiCastAutoStore.update { it.copy(assignBgm = intent.enabled) }
        }
    }
}

@Composable
fun AiCastAutoSettingsRoute(viewModel: AiCastAutoSettingsViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    AiCastAutoSettings(state, viewModel::onIntent)
}

@Composable
private fun AiCastAutoSettings(state: AiCastAutoUiState, onIntent: (AiCastAutoIntent) -> Unit) {
    var preview by remember(state.aheadChapters) { mutableFloatStateOf(state.aheadChapters.toFloat()) }
    Column {
        TinySwitchSettingItem(
            title = stringResource(R.string.feature_reading_cast_auto_title),
            description = stringResource(R.string.feature_reading_cast_auto_summary),
            checked = state.readingEnabled,
            color = Color.Transparent,
            onCheckedChange = { onIntent(AiCastAutoIntent.SetReadingEnabled(it)) },
        )
        TinySwitchSettingItem(
            title = stringResource(R.string.feature_readaloud_cast_auto_title),
            description = stringResource(R.string.feature_readaloud_cast_auto_summary),
            checked = state.enabled,
            color = Color.Transparent,
            onCheckedChange = { onIntent(AiCastAutoIntent.SetEnabled(it)) },
        )
        TinySwitchSettingItem(
            title = stringResource(R.string.feature_readaloud_cast_auto_bgm),
            description = stringResource(R.string.feature_readaloud_cast_auto_bgm_summary),
            checked = state.assignBgm,
            color = Color.Transparent,
            onCheckedChange = { onIntent(AiCastAutoIntent.SetAssignBgm(it)) },
        )
        TinySliderSettingItem(
            title = stringResource(R.string.feature_readaloud_cast_auto_ahead),
            description = stringResource(R.string.feature_readaloud_cast_auto_ahead_summary, preview.roundToInt()),
            value = preview,
            valueRange = 0f..100f,
            steps = 99,
            enabled = state.enabled || state.readingEnabled,
            color = Color.Transparent,
            onValueChange = { preview = it },
            onValueChangeFinished = { onIntent(AiCastAutoIntent.SetAheadChapters(preview.roundToInt())) },
        )
    }
}
