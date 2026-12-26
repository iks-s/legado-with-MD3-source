package io.legado.app.data.repository

import io.legado.app.domain.model.SceneMediaPromptFormat

internal data class CompiledScenePrompt(
    val positive: String,
    val negative: String,
    val appliedCustomInstructions: List<String>,
)

/** The only place where the final image prompt's semantic layers are ordered. */
internal object ScenePromptCompiler {
    fun compile(
        format: SceneMediaPromptFormat,
        scene: String,
        worldStyle: String,
        identity: List<String>,
        continuity: List<String>,
        objects: List<String>,
        positiveBase: String,
        characterPrompt: String,
        style: String,
        presetRules: List<String>,
        negativeBase: String,
        contentGuard: String,
        negativeRules: List<String>,
    ): CompiledScenePrompt {
        val positiveParts = buildList {
            positiveBase.takeIf(String::isNotBlank)?.let(::add)
            add(scene)
            worldStyle.takeIf(String::isNotBlank)?.let { add("Book-wide art direction: $it") }
            identity.filter(String::isNotBlank).takeIf { it.isNotEmpty() }?.let { add(it.joinToString("\n")) }
            continuity.filter(String::isNotBlank).takeIf { it.isNotEmpty() }?.let { add(it.joinToString("\n")) }
            objects.filter(String::isNotBlank).takeIf { it.isNotEmpty() }?.let { add(it.joinToString("\n")) }
            characterPrompt.takeIf(String::isNotBlank)?.let { add("User character instruction: $it") }
            presetRules.filter(String::isNotBlank).forEach(::add)
            style.takeIf(String::isNotBlank)?.let { add(it) }
        }
        val negativeParts = buildList {
            negativeBase.takeIf(String::isNotBlank)?.let(::add)
            contentGuard.takeIf(String::isNotBlank)?.let(::add)
            negativeRules.filter(String::isNotBlank).forEach(::add)
        }
        val applied = buildList {
            if (positiveBase.isNotBlank()) add("positivePrompt")
            if (characterPrompt.isNotBlank()) add("characterPrompt")
            if (style.isNotBlank()) add("style")
            if (presetRules.isNotEmpty()) add("presets")
            if (negativeBase.isNotBlank()) add("negativePrompt")
            if (contentGuard.isNotBlank()) add("contentGuard")
        }
        return CompiledScenePrompt(
            positive = positiveParts.joinToString("\n").let { if (format == SceneMediaPromptFormat.TAGS) it.replace("\n", ", ") else it },
            negative = negativeParts.joinToString(", "),
            appliedCustomInstructions = applied,
        )
    }
}
