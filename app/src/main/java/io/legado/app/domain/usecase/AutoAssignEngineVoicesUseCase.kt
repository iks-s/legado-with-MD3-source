package io.legado.app.domain.usecase

import com.google.gson.JsonParser
import io.legado.app.domain.gateway.AiProfileGateway
import io.legado.app.domain.gateway.AiTextGateway
import io.legado.app.domain.gateway.BookKnowledgeGateway
import io.legado.app.domain.gateway.ReadAloudVoiceGateway
import io.legado.app.domain.model.AiGenerateRequest
import io.legado.app.domain.model.AiMessage
import io.legado.app.domain.model.AiTaskType
import io.legado.app.domain.model.readaloud.BookVoiceBinding
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.utils.GSON

class AutoAssignEngineVoicesUseCase(
    private val aiProfileGateway: AiProfileGateway,
    private val aiTextGateway: AiTextGateway,
    private val knowledge: BookKnowledgeGateway,
    private val voiceGateway: ReadAloudVoiceGateway,
) {
    suspend fun assign(bookUrl: String, engineId: String): Result<Int> = runCatching {
        val voices = voiceGateway.getEnabledVoices().filter {
            it.engineType == ReadAloudVoice.ENGINE_CLOUD && it.engineId == engineId && it.available
        }
        if (voices.isEmpty()) return@runCatching 0
        val profiles = knowledge.getCharacterProfiles(bookUrl, 500).filter { it.status == 1 }
        val bindings = voiceGateway.getBindings(bookUrl)
        val currentEngineBindings = bindings.filter {
            it.subjectType == BookVoiceBinding.SUBJECT_CHARACTER_ENGINE &&
                it.subjectId.startsWith("$engineId|")
        }.associateBy { it.subjectId.removePrefix("$engineId|") }
        val pending = profiles.filter { it.id !in currentEngineBindings }
        if (pending.isEmpty()) return@runCatching 0
        val model = aiProfileGateway.getTaskPreset(AiTaskType.CHAT)?.model
            ?: error("没有可用于音色分配的聊天模型")
        val input = GSON.toJson(mapOf(
            "characters" to pending.map { character ->
                mapOf(
                    "id" to character.id,
                    "name" to character.name,
                    "gender" to character.visualGender.ifBlank { character.voiceGender },
                    "age" to character.age,
                    "role" to character.role,
                    "personality" to character.personality,
                )
            },
            "voices" to voices.map { voice ->
                mapOf("id" to voice.id, "name" to voice.displayName, "traits" to voice.traitsJson)
            },
        ))
        val response = aiTextGateway.generate(AiGenerateRequest(
            model = model,
            messages = listOf(
                AiMessage("system", "根据人物档案为当前 TTS 引擎选择最匹配的音色。只返回 JSON：{\"assignments\":[{\"characterId\":\"\",\"voiceId\":\"\",\"reason\":\"\",\"confidence\":0.0}]}。只使用给定人物和音色，不要改写其他引擎绑定。"),
                AiMessage("user", input),
            ),
            params = model.defaultParams.copy(maxOutputTokens = 1800),
            timeoutMillis = 90_000,
        )).getOrThrow().text
        val root = JsonParser.parseString(response.substringAfter('{').substringBeforeLast('}') ).asJsonObject
        val assignments = root.getAsJsonArray("assignments") ?: return@runCatching 0
        var count = 0
        assignments.forEach { element ->
            val item = element.asJsonObject
            val characterId = item.get("characterId")?.asString.orEmpty()
            val voiceId = item.get("voiceId")?.asString.orEmpty()
            if (pending.none { it.id == characterId } || voices.none { it.id == voiceId }) return@forEach
            voiceGateway.upsertBinding(BookVoiceBinding(
                bookUrl = bookUrl,
                subjectType = BookVoiceBinding.SUBJECT_CHARACTER_ENGINE,
                subjectId = "$engineId|$characterId",
                voiceId = voiceId,
                locked = false,
                source = BookVoiceBinding.SOURCE_AUTO,
                confidence = item.get("confidence")?.asFloat ?: 0.75f,
            ))
            count++
        }
        count
    }
}
