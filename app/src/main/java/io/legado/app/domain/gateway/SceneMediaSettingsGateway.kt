package io.legado.app.domain.gateway

import io.legado.app.domain.model.SceneMediaSettings
import kotlinx.coroutines.flow.StateFlow

interface SceneMediaSettingsGateway {
    val settings: StateFlow<SceneMediaSettings>
    fun update(transform: (SceneMediaSettings) -> SceneMediaSettings)
}
