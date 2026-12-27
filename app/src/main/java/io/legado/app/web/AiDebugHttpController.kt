package io.legado.app.web

import com.google.gson.JsonObject
import io.legado.app.domain.gateway.AiDebugSettingsGateway
import io.legado.app.domain.gateway.AiToolGateway
import io.legado.app.domain.model.AiToolCall
import io.legado.app.utils.GSON
import org.koin.core.context.GlobalContext

/** Small authenticated bridge for the dsh-go companion plugin. */
object AiDebugHttpController {
    private fun gateway() = GlobalContext.get().get<AiDebugSettingsGateway>()
    private fun authorized(token: String?): Boolean = gateway().enabled.value && token == gateway().token()

    suspend fun read(callBody: String, token: String?): String {
        if (!authorized(token)) return GSON.toJson(mapOf("ok" to false, "error" to "AI 调试接口未开启或令牌无效"))
        val args = runCatching { GSON.fromJson(callBody, JsonObject::class.java) }.getOrNull() ?: JsonObject()
        val result = GlobalContext.get().get<AiToolGateway>().execute(AiToolCall("dsh-http", "read_ai_debug", args.toString()))
        return result.content
    }

    suspend fun update(callBody: String, token: String?): String {
        if (!authorized(token)) return GSON.toJson(mapOf("ok" to false, "error" to "AI 调试接口未开启或令牌无效"))
        val args = runCatching { GSON.fromJson(callBody, JsonObject::class.java) }.getOrNull() ?: JsonObject()
        val result = GlobalContext.get().get<AiToolGateway>().execute(AiToolCall("dsh-http", "update_ai_debug_settings", args.toString()))
        return result.content
    }

    suspend fun rollback(token: String?): String {
        if (!authorized(token)) return GSON.toJson(mapOf("ok" to false, "error" to "AI 调试接口未开启或令牌无效"))
        val result = GlobalContext.get().get<AiToolGateway>().execute(AiToolCall("dsh-http", "rollback_ai_debug_settings", "{}"))
        return result.content
    }

    fun status(): Map<String, Any?> = mapOf("enabled" to gateway().enabled.value, "tokenRequired" to true)
}
