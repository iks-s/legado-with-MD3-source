package io.legado.app.domain.model

import androidx.compose.runtime.Stable
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

@Serializable
enum class SceneMediaKind { IMAGE, VIDEO }

@Serializable
enum class SceneMediaPreset { DIRECTOR, ILLUSTRATION }

@Serializable
enum class SceneMediaPromptFormat { NATURAL_LANGUAGE, TAGS }

const val DEFAULT_SCENE_IMAGE_TIMEOUT_SECONDS = 600
const val DEFAULT_WORLD_STYLE_GENERATION_PROMPT = "只根据书名、简介和当前章节原文，写一段可复用的英文视觉风格指南。不得编造建筑、服饰或道具；只描述原文确立的时代、地点、色彩、材质、光影和画面技法。"
const val DEFAULT_DEEP_VISUAL_PROFILE_PROMPT = "深度优化已有人物档案：细化脸型、眼鼻唇比例、肤色/族裔外观、发际线、发型发色、体型轮廓、衣物款式材质、配色和标志配饰。固定人物身份和设计，不要因场景、镜头或灯光改变脸和衣服。只有原文明示换装或季节变化时才更新当章服装；冬季等季节有原文/章节时间依据时，为当章状态添加合适外套、围巾等层次，不改永久服装基线。每个涉及人物都更新关系/立场和结构化时间线（外貌、服装、表情、动作、关系、证据），不要写剧情流水账。自动选择非正史动漫/游戏形象参考或原创角色原型并保存，不要求用户手填。"

@Serializable
enum class SceneMediaPlacement { SCENE, START, END }

@Serializable
enum class SceneMediaPresetCategory {
    COMIC_STORYBOARD, REALISTIC_ACTION, DIRECTOR, CHARACTER, PROMPT, STYLE, NEGATIVE_RULE,
    WORLD_BOOK, SCENE_SELECTION, COMPOSITION, CHARACTER_POSITION, CHARACTER_PROFILE,
}

@Serializable
enum class SceneMediaPresetRequest {
    FINAL_IMAGE_PROMPT, FINAL_VIDEO_PROMPT, WORLD_STYLE, SCENE_SELECTION, SCENE_COMPOSITION, CHARACTER_POSITION, CHARACTER_PROFILE,
}

@Stable
@Serializable
data class SceneMediaDeepProfileProgress(
    val bookUrl: String? = null,
    val completedChapters: Int = 0,
    val totalChapters: Int = 0,
    val chapterTitle: String = "",
    val reasoning: String = "",
    val response: String = "",
    val rawResponse: String = "",
    val active: Boolean = false,
    val error: String? = null,
)

@Stable
data class KnowledgeAvatarProgress(
    val bookUrl: String? = null,
    val completed: Int = 0,
    val total: Int = 0,
    val currentName: String = "",
    val active: Boolean = false,
    val error: String? = null,
)

@Stable
@Serializable
data class SceneChapterStoryline(
    val bookUrl: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val summary: String,
    val evidence: String = "",
    val continuation: String = "",
    val characterNames: List<String> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
)


@Serializable
enum class SceneMediaPromptTarget { ALL, MALE, FEMALE }

@Stable
@Serializable
data class SceneMediaPresetEntry(
    val id: String,
    val category: SceneMediaPresetCategory,
    val name: String = "",
    val text: String = "",
    val enabled: Boolean = true,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val target: SceneMediaPromptTarget = SceneMediaPromptTarget.ALL,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val request: SceneMediaPresetRequest = SceneMediaPresetRequest.FINAL_IMAGE_PROMPT,
) {
    /** Scope is part of the instruction, never evidence for inventing a character or gender. */
    fun referenceRule(): String = when (target) {
        SceneMediaPromptTarget.ALL -> "${category.name.replace('_', ' ')}: $text"
        SceneMediaPromptTarget.MALE -> "Apply only to explicitly confirmed male characters already present in this scene; omit for all other or unknown genders, and never add a person to satisfy this rule: $text"
        SceneMediaPromptTarget.FEMALE -> "Apply only to explicitly confirmed female characters already present in this scene; omit for all other or unknown genders, and never add a person to satisfy this rule: $text"
    }
}

/** Null fields inherit the global setting; an empty string explicitly clears the text. */
@Stable
@Serializable
data class SceneMediaBookSettings(
    val style: String? = null,
    val useCharacterProfiles: Boolean? = null,
    val useCharacterReferences: Boolean? = null,
    val characterPrompt: String? = null,
    val autoVisualProfiles: Boolean? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Stable
@Serializable
data class SceneMediaSettings(
    val enabled: Boolean = false,
    val lookahead: Int = 5,
    /** Maximum simultaneous image requests; the runtime may reduce this after provider throttling. */
    val imageConcurrency: Int = 2,
    val poseRecipeId: String = "",
    val costumeRecipeId: String = "",
    val portraitRecipeId: String = "",
    val characterRecipeId: String = "",
    val modelId: String = "",
    val textModelId: String = "",
    val deepVisualModelId: String = "",
    val deepVisualEnabled: Boolean = false,
    val deepVisualIntervalChapters: Int = 5,
    val deepVisualWindowChapters: Int = 5,
    val deepVisualPrompt: String = DEFAULT_DEEP_VISUAL_PROFILE_PROMPT,
    val kind: SceneMediaKind = SceneMediaKind.IMAGE,
    val preset: SceneMediaPreset = SceneMediaPreset.DIRECTOR,
    val placement: SceneMediaPlacement = SceneMediaPlacement.SCENE,
    val sceneLimit: Int = 1,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val sceneSelectionPrompt: String = DEFAULT_SCENE_SELECTION_PROMPT,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val compositionPrompt: String = "",
    /** Optional positive prompt applied to every generated image after scene analysis. */
    val positivePrompt: String = "",
    val style: String = "",
    val worldStyleGenerationPrompt: String = DEFAULT_WORLD_STYLE_GENERATION_PROMPT,
    val negativePrompt: String = "",
    val promptFormat: SceneMediaPromptFormat = SceneMediaPromptFormat.NATURAL_LANGUAGE,
    val imageTimeoutSeconds: Int = DEFAULT_SCENE_IMAGE_TIMEOUT_SECONDS,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val presets: List<SceneMediaPresetEntry> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val bookSettings: Map<String, SceneMediaBookSettings> = emptyMap(),
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val useCharacterProfiles: Boolean = true,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val useCharacterReferences: Boolean = true,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val characterPrompt: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val autoVisualProfiles: Boolean = true,
    /**
     * Content limits appended to every image prompt. Defaults to the protective wording that
     * used to be hard-coded; editable so it can be tightened or removed by the user.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val contentGuard: String = DEFAULT_CONTENT_GUARD,
    /** Reader-only presentation controls; excluded from generation identity. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val displayWidthFraction: Float = 1f,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val displayCornerRadiusDp: Float = 0f,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val displayFullPage: Boolean = false,
    /** Requested output ratio sent to providers that support it. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val imageAspectRatio: String = "1:1",
    /** Explicit pixel dimensions; blank preserves the provider/model default. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val imageSize: String = "",
    /** Fixed seed for repeatable regeneration when the provider supports it. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val imageSeed: Long? = null,
) {
    internal fun normalized() = copy(
        lookahead = lookahead.coerceIn(1, 20),
        imageConcurrency = imageConcurrency.coerceIn(1, 10),
        poseRecipeId = poseRecipeId.trim().take(100),
        costumeRecipeId = costumeRecipeId.trim().take(100),
        portraitRecipeId = portraitRecipeId.trim().take(100),
        characterRecipeId = characterRecipeId.trim().take(100),
        sceneLimit = sceneLimit.coerceIn(1, 3),
        sceneSelectionPrompt = if (sceneSelectionPrompt == DEFAULT_SCENE_SELECTION_PROMPT) sceneSelectionPrompt
            else sceneSelectionPrompt.trim().take(8000),
        compositionPrompt = compositionPrompt.trim().take(8000),
        modelId = modelId.trim(),
        textModelId = textModelId.trim(),
        deepVisualModelId = deepVisualModelId.trim(),
        deepVisualIntervalChapters = deepVisualIntervalChapters.coerceIn(1, 100),
        deepVisualWindowChapters = deepVisualWindowChapters.coerceIn(1, 20),
        deepVisualPrompt = deepVisualPrompt.trim().take(16_000).ifBlank { DEFAULT_DEEP_VISUAL_PROFILE_PROMPT },
        positivePrompt = positivePrompt.trim().take(2000),
        style = style.trim().take(1000),
        worldStyleGenerationPrompt = worldStyleGenerationPrompt.trim().take(8000).ifBlank { DEFAULT_WORLD_STYLE_GENERATION_PROMPT },
        negativePrompt = negativePrompt.trim().take(1000),
        imageTimeoutSeconds = imageTimeoutSeconds.coerceIn(60, 1800),
        characterPrompt = characterPrompt.trim().take(1000),
        contentGuard = contentGuard.trim().take(1000),
        displayWidthFraction = displayWidthFraction.coerceIn(0.25f, 1f),
        displayCornerRadiusDp = displayCornerRadiusDp.coerceIn(0f, 48f),
        imageAspectRatio = imageAspectRatio.trim().takeIf { it.isEmpty() || it in setOf("1:1", "3:4", "4:3", "9:16", "16:9") } ?: "",
        // Keep invalid stored values visible so validation can reject them before paid work.
        imageSize = normalizeImageSize(imageSize) ?: imageSize.trim(),
        imageSeed = imageSeed?.coerceAtLeast(0L),
        presets = presets.map { it.copy(name = it.name.trim().take(100), text = it.text.trim().take(1000)) },
        bookSettings = bookSettings.mapValues { (_, value) ->
            value.copy(
                style = value.style?.trim()?.take(1000),
                characterPrompt = value.characterPrompt?.trim()?.take(1000),
            )
        }.filter { (bookUrl, value) -> bookUrl.isNotBlank() && value != SceneMediaBookSettings() },
    )

    /** Resolve one book's generation options without carrying any saved book overrides. */
    fun effectiveForBook(bookUrl: String): SceneMediaSettings = effective(bookSettings[bookUrl])

    private fun effective(book: SceneMediaBookSettings?) = copy(
        style = book?.style ?: style,
        useCharacterProfiles = book?.useCharacterProfiles ?: useCharacterProfiles,
        useCharacterReferences = book?.useCharacterReferences ?: useCharacterReferences,
        characterPrompt = book?.characterPrompt ?: characterPrompt,
        autoVisualProfiles = book?.autoVisualProfiles ?: autoVisualProfiles,
        presets = presets.filter { it.enabled && it.text.isNotBlank() },
        bookSettings = emptyMap(),
    )

    internal fun generationSettings(bookUrl: String? = null): SceneMediaSettings {
        val effective = effective(bookUrl?.let(bookSettings::get))
        return effective.copy(
            enabled = false,
            lookahead = 5,
            placement = SceneMediaPlacement.SCENE,
            // Names and IDs are editor metadata; preserve the order of the actual instructions.
            presets = effective.presets.map { it.copy(id = "", name = "") },
            useCharacterReferences = !effective.useCharacterProfiles || effective.useCharacterReferences,
            characterPrompt = if (effective.useCharacterProfiles) effective.characterPrompt else "",
            // Discovery affects new analyses, not the identity of previously paid chapter media.
            autoVisualProfiles = true,
            displayWidthFraction = 1f,
            displayCornerRadiusDp = 0f,
            displayFullPage = false,
            imageAspectRatio = effective.imageAspectRatio.trim(),
            imageSize = normalizeImageSize(effective.imageSize) ?: effective.imageSize.trim(),
            imageSeed = effective.imageSeed,
            // Transport timeout changes should affect retry behavior, not paid task identity.
            imageTimeoutSeconds = DEFAULT_SCENE_IMAGE_TIMEOUT_SECONDS,
        )
    }
}

@Serializable
data class ScenePromptRuleSuggestion(
    val category: String,
    val name: String,
    val text: String,
    val enabled: Boolean = true,
    val target: String = "ALL",
)

@Serializable
data class ScenePromptAdjustment(
    val positivePrompt: String? = null,
    val negativePrompt: String? = null,
    val style: String? = null,
    val rationale: String = "",
    val rules: List<ScenePromptRuleSuggestion> = emptyList(),
)

@Stable
data class SceneMediaStatus(
    val busy: Boolean = false,
    val bookUrl: String? = null,
    val chapterIndex: Int? = null,
    val message: String? = null,
    val error: String? = null,
    val completedCount: Int = 0,
)

@Stable
data class SceneMediaImageTestResult(
    val generationHttpStatus: Int?,
    val downloadHttpStatus: Int?,
    val width: Int,
    val height: Int,
    val byteCount: Int,
    val mimeType: String,
)

/** Semantic UTF-16 paragraph offset and original text, retained for explicit task retries. */
@Serializable
data class SceneMediaParagraph(val start: Int, val text: String)

internal fun SceneMediaSettings.forParagraphImage(bookUrl: String): SceneMediaSettings =
    effectiveForBook(bookUrl).copy(kind = SceneMediaKind.IMAGE, sceneLimit = 1, placement = SceneMediaPlacement.SCENE,
        sceneSelectionPrompt = DEFAULT_SCENE_SELECTION_PROMPT)

@Serializable
internal data class SceneMediaComposition(
    val setting: String = "",
    val location: String = "",
    val time: String = "",
    val weather: String = "",
    val lighting: String = "",
    val camera: String = "",
    val framing: String = "",
    val layout: String = "",
    val characterPositions: String = "",
    val action: String = "",
    val mood: String = "",
    val dayPhase: String = "",
    val eventContext: String = "",
    val wardrobeEvidence: String = "",
    val continuityScope: String = "",
)

@Serializable
internal data class SceneMediaPlan(
    val anchor: String = "",
    val characters: List<String> = emptyList(),
    val prompt: String,
    val anchorOffset: Int = -1,
    val composition: SceneMediaComposition = SceneMediaComposition(),
)

/**
 * Default image content limits. Kept as data (not a hard-coded prompt fragment) because the user
 * edits it; an empty string disables it entirely.
 */
const val DEFAULT_CONTENT_GUARD: String =
    "No gore, dismembered or mutilated bodies, exposed organs, torture, or injured children. " +
        "No explicit sexual content; suggest intimacy with light, distance, breath and fabric. " +
        "No text, captions, signatures or watermarks inside the picture."
