package io.legado.app.feature.readaloud.performance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.domain.model.readaloud.SpeechPerformanceReason
import io.legado.app.domain.model.readaloud.SpeechPerformanceStage
import io.legado.app.ui.widget.components.text.AppText

@Composable
internal fun ReadAloudPerformanceProgress(state: ReadAloudPerformanceUiState) {
    val stageText = stringResource(when (state.progressStage) {
        SpeechPerformanceStage.Idle -> R.string.feature_performance_status_idle
        SpeechPerformanceStage.Queued -> R.string.feature_performance_status_queued
        SpeechPerformanceStage.Throttled -> R.string.feature_performance_status_throttled
        SpeechPerformanceStage.Requesting -> R.string.feature_performance_status_requesting
        SpeechPerformanceStage.Validating -> R.string.feature_performance_status_validating
        SpeechPerformanceStage.Ready -> R.string.feature_performance_status_ready
        SpeechPerformanceStage.Unchanged -> R.string.feature_performance_status_unchanged
        SpeechPerformanceStage.Fallback -> R.string.feature_performance_status_fallback
        SpeechPerformanceStage.Skipped -> R.string.feature_performance_status_skipped
        SpeechPerformanceStage.Cancelled -> R.string.feature_performance_status_cancelled
    })
    val reason = when (state.progressReason) {
        SpeechPerformanceReason.None -> null
        SpeechPerformanceReason.Disabled -> R.string.feature_performance_reason_disabled
        SpeechPerformanceReason.UnsupportedVoice -> R.string.feature_performance_reason_voice
        SpeechPerformanceReason.NotPermitted -> R.string.feature_performance_reason_permission
        SpeechPerformanceReason.UnsuitableText -> R.string.feature_performance_reason_text
        SpeechPerformanceReason.NoModel -> R.string.feature_performance_reason_model
        SpeechPerformanceReason.RequestFailed -> R.string.feature_performance_reason_request
        SpeechPerformanceReason.TimedOut -> R.string.feature_performance_reason_timeout
        SpeechPerformanceReason.InvalidResponse -> R.string.feature_performance_reason_invalid
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AppText(text = if (state.progressCueIndex >= 0) {
            stringResource(R.string.feature_performance_status_cue, state.progressCueIndex + 1)
        } else stringResource(R.string.feature_performance_status_title))
        AppText(text = if (state.progressFromCache) {
            stringResource(R.string.feature_performance_status_cached, stageText)
        } else stageText)
        if (reason != null) AppText(text = stringResource(reason))
        if (state.progressStage.isRunning) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        AppText(text = stringResource(R.string.feature_performance_status_boundary))
    }
}
