package io.legado.app.help.readaloud.playback

import io.legado.app.domain.model.readaloud.CharacterPerformanceProfile
import io.legado.app.domain.model.readaloud.CloudTtsProviderType
import io.legado.app.help.readaloud.cast.VoicePoolStore

object CharacterPerformanceInstructionBuilder {
    const val VERSION = "character-performance-v1"

    private val supportedProviders = setOf(
        CloudTtsProviderType.OpenAiSpeech,
        CloudTtsProviderType.GeminiTts,
        CloudTtsProviderType.Mimo,
        CloudTtsProviderType.BreezeTts,
        CloudTtsProviderType.AlibabaCloud,
    )

    fun build(
        provider: CloudTtsProviderType,
        profile: CharacterPerformanceProfile?,
    ): String {
        if (provider !in supportedProviders || profile == null) return ""
        val role = profile.role.toRoleLabel()
        val voicePool = VoicePoolStore.poolNameOrEmpty(profile.voiceAgeBand).toSafeTraitText()
        val personality = profile.personality.toSafeTraitText()
        if (role.isBlank() && voicePool.isBlank() && personality.isBlank()) return ""
        return buildString {
            append("保持该角色的声音表演一致。")
            if (role.isNotBlank()) append("角色定位：$role。")
            if (voicePool.isNotBlank()) append("声音池：$voicePool。")
            if (personality.isNotBlank()) append("性格特征：$personality。")
            append("这些内容仅用于控制表演，不要朗读，也不要修改台词。")
        }
    }

    /** Stable timbre identity for MiMo VoiceDesign, derived only from the saved character profile. */
    fun buildMimoVoiceIdentity(profile: CharacterPerformanceProfile?): String {
        if (profile == null) return ""
        val role = profile.role.toRoleLabel()
        val gender = when (profile.voiceGender) {
            "male" -> "男性"
            "female" -> "女性"
            else -> ""
        }
        val age = profile.voiceAgeBand.toSafeTraitText()
        val personality = profile.personality.toSafeTraitText()
        val traits = listOfNotNull(
            role.takeIf(String::isNotBlank)?.let { "角色定位：$it" },
            gender.takeIf(String::isNotBlank)?.let { "声音性别：$it" },
            age.takeIf(String::isNotBlank)?.let { "年龄感：$it" },
            personality.takeIf(String::isNotBlank)?.let { "性格底色：$it" },
        )
        if (traits.isEmpty()) return ""
        return "固定音色身份：${traits.joinToString("；")}。跨句保持音色身份稳定；本条台词的情绪和场景只改变表演，不改变声线身份。"
    }

    private fun String.toRoleLabel(): String = when (trim()) {
        "male_lead" -> "男主角"
        "female_lead" -> "女主角"
        "male_supporting" -> "男性配角"
        "female_supporting" -> "女性配角"
        else -> ""
    }

    private fun String.toSafeTraitText(): String =
        replace(CONTROL_CHARACTERS, " ")
            .replace(WHITESPACE, " ")
            .trim()
            .take(MAX_PERSONALITY_LENGTH)

    private const val MAX_PERSONALITY_LENGTH = 240
    private val CONTROL_CHARACTERS = Regex("[\\p{Cc}\\p{Cf}]")
    private val WHITESPACE = Regex("\\s+")
}
