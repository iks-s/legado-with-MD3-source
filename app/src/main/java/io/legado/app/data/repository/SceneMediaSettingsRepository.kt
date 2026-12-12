package io.legado.app.data.repository

import android.content.Context
import io.legado.app.domain.gateway.SceneMediaSettingsGateway
import io.legado.app.domain.model.SceneMediaSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

class SceneMediaSettingsRepository(context: Context) : SceneMediaSettingsGateway {
    private val preferences = context.getSharedPreferences("scene_media", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(
        runCatching { preferences.getString("settings", null)?.let { Json.decodeFromString<SceneMediaSettings>(it) } }
            .getOrNull()?.normalized() ?: SceneMediaSettings(),
    )
    override val settings = state.asStateFlow()

    @Synchronized
    override fun update(transform: (SceneMediaSettings) -> SceneMediaSettings) {
        val next = transform(state.value).normalized()
        if (next == state.value) return
        preferences.edit().putString("settings", Json.encodeToString(SceneMediaSettings.serializer(), next)).apply()
        state.value = next
    }
}
