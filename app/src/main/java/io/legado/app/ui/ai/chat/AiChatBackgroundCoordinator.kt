package io.legado.app.ui.ai.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Keeps chat generation alive while the chat destination is covered by another app page. */
class AiChatBackgroundCoordinator {
    data class Approval(
        val id: String,
        val title: String,
        val description: String,
        val confirm: () -> Unit,
        val reject: () -> Unit,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _approval = MutableStateFlow<Approval?>(null)
    val approval = _approval.asStateFlow()

    fun launch(block: suspend CoroutineScope.() -> Unit): Job = scope.launch(block = block)

    fun requestApproval(approval: Approval) {
        _approval.value = approval
    }

    fun resolveApproval(id: String, approved: Boolean) {
        val current = _approval.value?.takeIf { it.id == id } ?: return
        _approval.value = null
        if (approved) current.confirm() else current.reject()
    }

    fun clearApproval(id: String) {
        if (_approval.value?.id == id) _approval.value = null
    }
}
