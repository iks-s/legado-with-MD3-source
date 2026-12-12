package io.legado.app.feature.illustration

import io.legado.app.domain.gateway.AiProfileGateway
import io.legado.app.domain.gateway.AiTextGateway
import io.legado.app.domain.model.AiGenerateRequest
import io.legado.app.domain.model.AiMessage
import io.legado.app.domain.model.AiTaskType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun translateScenePromptForDisplay(
    source: String,
    profiles: AiProfileGateway,
    text: AiTextGateway,
): String = withContext(Dispatchers.IO) {
    if (source.isBlank()) return@withContext ""
    val model = checkNotNull(profiles.getTaskPreset(AiTaskType.CHAT)?.model) { "no text model" }
    text.generate(
        AiGenerateRequest(
            model = model,
            messages = listOf(
                AiMessage(
                    "system",
                    "Translate the supplied English image-generation prompt into clear Simplified Chinese for display only. Preserve names, placeholders, ordering, and all constraints. Return only the Chinese translation.",
                ),
                AiMessage("user", source),
            ),
            params = model.defaultParams.copy(maxOutputTokens = 1200),
            timeoutMillis = 60_000,
        ),
    ).getOrThrow().text.trim().also { check(it.isNotBlank()) { "empty translation" } }
}

internal fun SceneMediaUiState.scenePromptSources(): List<String> = buildList {
    add(settings.style)
    add(settings.negativePrompt)
    add(settings.characterPrompt)
    add(settings.contentGuard)
    currentBookUrl?.let(settings.bookSettings::get)?.let { book ->
        book.style?.let(::add)
        book.characterPrompt?.let(::add)
    }
    addAll(settings.presets.map { it.text })
    add(worldStyle?.visualStyle.orEmpty())
    addAll(visualProfiles.map { it.prompt })
    addAll(tasks.flatMap { it.prompts })
    addAll(tasks.flatMap { task -> task.assets.map { it.prompt } })
}.filter(String::isNotBlank).distinct()
