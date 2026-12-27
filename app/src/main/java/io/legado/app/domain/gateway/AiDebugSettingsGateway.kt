package io.legado.app.domain.gateway

import kotlinx.coroutines.flow.StateFlow

interface AiDebugSettingsGateway {
    val enabled: StateFlow<Boolean>
    fun setEnabled(value: Boolean)
    fun changedAt(): Long
    fun token(): String
    fun regenerateToken(): String
}
