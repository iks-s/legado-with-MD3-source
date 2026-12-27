package io.legado.app.data.repository

import android.content.Context
import io.legado.app.domain.gateway.AiDebugSettingsGateway
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class AiDebugSettingsRepository(context: Context) : AiDebugSettingsGateway {
    private val preferences = context.getSharedPreferences("ai_debug_interface", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(preferences.getBoolean("enabled", false))
    override val enabled = state.asStateFlow()
    override fun setEnabled(value: Boolean) {
        preferences.edit().putBoolean("enabled", value).putLong("changedAt", System.currentTimeMillis()).apply()
        state.value = value
    }
    override fun changedAt(): Long = preferences.getLong("changedAt", 0L)
    override fun token(): String = preferences.getString("token", null) ?: regenerateToken()
    override fun regenerateToken(): String = UUID.randomUUID().toString().replace("-", "").also {
        preferences.edit().putString("token", it).apply()
    }
}
