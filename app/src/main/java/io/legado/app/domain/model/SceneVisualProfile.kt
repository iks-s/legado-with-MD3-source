package io.legado.app.domain.model

import kotlinx.serialization.Serializable
import java.util.Locale

@Serializable
internal data class SceneVisualProfile(
    val id: String,
    val name: String,
    val aliases: List<String>,
    val firstChapter: Int,
    val firstOffset: Int,
    val evidence: String,
    val evidenceEnd: Int = firstOffset,
    val observed: String = "",
    val assumptions: String = "",
    /** Stable textual appearance for image consistency: age, face, hair, build and distinctive traits. */
    val stableAppearance: String = "",
    /** Fixed visual fields, kept explicit so later chapters can preserve them. */
    val age: String = "",
    val hairstyle: String = "",
    val hairColor: String = "",
    val makeup: String = "",
    val bodyBuild: String = "",
    val cupSize: String = "",
    val colorPalette: String = "",
    val signatureAccessory: String = "",
    val wardrobeBaseline: String = "",
    val personality: String = "",
    val relationships: String = "",
    val animeReference: String = "",
    /** Explicit gender attribute, kept separate so image prompts cannot lose it inside free text. */
    val gender: String = "unknown",
    /** Subject species/type: human, alien, demon, half-demon, dog, spaceship, equipment, planet, etc. */
    val race: String = "unknown",
    val manualRace: String? = null,
    val manualGender: String? = null,
    /** Optional anime/game character reference used as a visual continuity hint. */
    val manualAnimeReference: String? = null,
    /** User-defined property names that chapter analysis must fill when evidence is available. */
    val customAttributeNames: List<String> = emptyList(),
    /** AI-filled values for user-defined visual attribute keys. */
    val customAttributes: Map<String, String> = emptyMap(),
    /** User-editable definitions and overrides; map keys are the attribute names. */
    val manualCustomAttributes: Map<String, String> = emptyMap(),
    val enrichment: SceneVisualObservation? = null,
    /** Chapter-scoped state; latest applicable observation supplies dynamic appearance. */
    val dynamicStates: List<SceneVisualState> = emptyList(),
    /** Chapter-level plot and character-state timeline summaries used to explain changes such as removing a mask. */
    val timeline: List<SceneVisualTimelineEntry> = emptyList(),
    val manualPrompt: String? = null,
    /** User-authored stable appearance, separate from discovered evidence and assumptions. */
    val manualAppearance: String? = null,
    /** User-authored scene state for the profile's first/current chapter, without changing evidence history. */
    val manualState: SceneVisualState? = null,
    /** Character profiles drive casting; item profiles keep recurring props, pets and effects stable. */
    val kind: String = KIND_CHARACTER,
    /** Clothing described for this scene; kept stable across scenes unless the plot changes it. */
    val wardrobe: String = "",
    /** Evidence-backed permanent changes only; ordinary AI guesses are ignored. */
    val stableUpdates: List<SceneVisualObservation> = emptyList(),
) {
    fun visibleAt(chapter: Int, offset: Int = Int.MAX_VALUE) =
        firstChapter < chapter || (firstChapter == chapter && firstOffset <= offset)

    fun matchesAt(name: String, chapter: Int, offset: Int): Boolean =
        sceneVisualName(this.name) == sceneVisualName(name) ||
            ((firstChapter < chapter || (firstChapter == chapter && evidenceEnd <= offset)) &&
                aliases.any { sceneVisualName(it) == sceneVisualName(name) })

    fun promptAt(chapter: Int, offset: Int = Int.MAX_VALUE): String {
        val details = run {
        val applicable = dynamicStates.filter { it.chapter < chapter || (it.chapter == chapter && it.offset <= offset) }
        val orderedChanges = timeline.asSequence()
            .filter { it.chapter <= chapter && (it.decision == ContinuityDecision.CHANGE || it.decision == ContinuityDecision.KEEP) }
            .sortedWith(compareBy<SceneVisualTimelineEntry> { it.chapter }.thenBy { it.sceneOrder })
            .toList()
        val explicitWardrobe = orderedChanges.asReversed().firstOrNull { entry ->
            entry.decision == ContinuityDecision.CHANGE && entry.stateChanges.contains("clothing") && entry.evidence.isNotBlank()
        }?.stateChanges?.substringAfter("->", "")?.substringBefore(';')?.trim()?.takeIf(String::isNotBlank)
        fun <T> latest(value: (SceneVisualState) -> T): T? = applicable.asSequence()
            .filter { value(it).toString().isNotBlank() }
            .maxWithOrNull(compareBy<SceneVisualState> { it.chapter }.thenBy { it.offset })
            ?.let(value)
        val latestClothingState = applicable.asSequence()
            .filter { (it.hasDirectClothingEvidence || it.explicitClothingChange) && it.clothing.isNotBlank() }
            .maxWithOrNull(compareBy<SceneVisualState> { it.chapter }.thenBy { it.offset })
            ?.clothing ?: explicitWardrobe
        val stateText = listOfNotNull(
            (manualState?.clothing?.takeIf(String::isNotBlank) ?: latestClothingState)?.let { "clothing: $it" },
            (manualState?.expression?.takeIf(String::isNotBlank) ?: latest { it.expression })?.let { "expression: $it" },
            (manualState?.itemState?.takeIf(String::isNotBlank) ?: latest { it.itemState })?.let { "state: $it" },
        ).joinToString("; ")
        val attributes = customAttributes + manualCustomAttributes
        val fixedAge = attributes["年龄"]?.takeIf(String::isNotBlank) ?: age
        val fixedHair = attributes["发型"]?.takeIf(String::isNotBlank) ?: hairstyle
        val fixedHairColor = attributes["发色"]?.takeIf(String::isNotBlank) ?: hairColor
        val fixedWardrobe = attributes["标准服装"]?.takeIf(String::isNotBlank) ?: wardrobeBaseline.ifBlank { wardrobe }
        listOfNotNull(
            manualPrompt?.takeIf(String::isNotBlank)?.let { "user visual instruction: $it" },
            (manualGender ?: gender).takeIf { kind == KIND_CHARACTER && it.isNotBlank() && it != "unknown" }?.let { "gender: $it" },
            fixedAge.takeIf(String::isNotBlank)?.let { "apparent age: $it" },
            fixedHair.takeIf(String::isNotBlank)?.let { "hairstyle: $it" },
            fixedHairColor.takeIf(String::isNotBlank)?.let { "hair color: $it" },
            makeup.takeIf(String::isNotBlank)?.let { "妆容: $it" },
            bodyBuild.takeIf(String::isNotBlank)?.let { "体型: $it（丰腴指丰满曲线与自然体脂，不是肥胖）" },
            cupSize.takeIf(String::isNotBlank)?.let { "胸型/罩杯: $it" },
            colorPalette.takeIf(String::isNotBlank)?.let { "专属配色: $it" },
            signatureAccessory.takeIf(String::isNotBlank)?.let { "标志配饰: $it" },
            (manualAnimeReference?.takeIf(String::isNotBlank) ?: animeReference.takeIf(String::isNotBlank))?.let { "anime/game visual reference: $it" },
            attributes.entries.filterNot { it.key in setOf("年龄", "发型", "发色", "标准服装") }.mapNotNull { (name, value) ->
                value.takeIf(String::isNotBlank)?.let { "$name: $it" }
            }.takeIf { it.isNotEmpty() }?.joinToString("; "),
            (manualAppearance?.takeIf(String::isNotBlank) ?: stableAppearance.takeIf(String::isNotBlank)),
            observed.takeIf { it.isNotBlank() && (firstChapter < chapter || (firstChapter == chapter && evidenceEnd <= offset)) },
            stableUpdates.asSequence()
                .filter { it.chapter < chapter || (it.chapter == chapter && it.offset <= offset) }
                .maxWithOrNull(compareBy<SceneVisualObservation> { it.chapter }.thenBy { it.offset })?.text,
            enrichment?.takeIf { it.chapter < chapter || (it.chapter == chapter && it.offset <= offset) }?.text,
            stateText.takeIf(String::isNotBlank),
            // Stable wardrobe is always emitted unless a chapter explicitly marks a clothing change.
            latestClothingState?.let { "confirmed current clothing: $it; preserve this exact outfit" },
            fixedWardrobe.takeIf { it.isNotBlank() && kind == KIND_CHARACTER && latestClothingState.isNullOrBlank() }
                ?.let { "固定衣柜清单（请用简体中文表达）：$it；本章无明确换装时逐项保持不变" },
            "人物档案输出语言：简体中文；已有英文属性先翻译后使用",
            assumptions.takeIf(String::isNotBlank),
            // Chapter story timelines are displayed separately. They are deliberately excluded
            // from the per-character image prompt so an old standing/sitting/action state cannot
            // override the current scene composition.
        ).joinToString("; ")
        }
        val subjectType = (manualRace ?: race).takeIf { it.isNotBlank() && it != "unknown" }
            ?.let { "race/species: $it" }
        return listOfNotNull(subjectType, details.takeIf(String::isNotBlank)).joinToString("; ")
    }
}

@Serializable
data class SceneVisualProfileAiProposal(
    val gender: String = "unknown",
    val race: String = "unknown",
    val stableAppearance: String = "",
    val age: String = "",
    val hairstyle: String = "",
    val hairColor: String = "",
    val makeup: String = "",
    val bodyBuild: String = "",
    val cupSize: String = "",
    val colorPalette: String = "",
    val signatureAccessory: String = "",
    val wardrobeBaseline: String = "",
    val personality: String = "",
    val relationships: String = "",
    val animeReference: String = "",
    val relationshipUpdates: List<SceneVisualRelationshipCandidate> = emptyList(),
    val clothing: String = "",
    val explicitClothingChange: Boolean = false,
    val expression: String = "",
    val action: String = "",
    val location: String = "",
    val weather: String = "",
    val lighting: String = "",
    val itemState: String = "",
    val customAttributes: Map<String, String> = emptyMap(),
    val timelineSummary: String = "",
    val stateChanges: String = "",
    val evidence: String = "",
)

@Serializable
internal data class SceneVisualTimelineEntry(
    val chapter: Int,
    val chapterTitle: String = "",
    val summary: String,
    val evidence: String = "",
    val stateChanges: String = "",
    val sceneOrder: Int = 0,
    val season: String = "",
    val location: String = "",
    val peoplePositions: String = "",
    val eventStatus: String = "",
    val decision: ContinuityDecision = ContinuityDecision.UNKNOWN,
    val scope: String = "SCENE",
)

@Serializable
internal enum class ContinuityDecision { CHANGE, KEEP, UNKNOWN }

@Serializable
data class SceneVisualRelationshipCandidate(
    val targetName: String = "",
    val relationType: String = "",
    val summary: String = "",
    val attitude: String = "",
    val evidence: String = "",
    val confidence: Float = 0.75f,
)

@Serializable
internal data class SceneVisualObservation(val text: String, val chapter: Int, val offset: Int, val evidence: String)

@Serializable
internal data class SceneVisualState(
    val chapter: Int,
    val offset: Int,
    val evidence: String,
    val clothing: String = "",
    val expression: String = "",
    val explicitClothingChange: Boolean = false,
    val weather: String = "",
    val lighting: String = "",
    val itemState: String = "",
    val action: String = "",
    val location: String = "",
    /** Direct current-chapter clothing description, even when it is not phrased as a change. */
    val hasDirectClothingEvidence: Boolean = false,
) {
    fun promptText(): String = listOfNotNull(
        clothing.takeIf(String::isNotBlank)?.let { "clothing: $it" },
        expression.takeIf(String::isNotBlank)?.let { "expression: $it" },
        weather.takeIf(String::isNotBlank)?.let { "weather: $it" },
        lighting.takeIf(String::isNotBlank)?.let { "lighting: $it" },
        itemState.takeIf(String::isNotBlank)?.let { "state: $it" },
        action.takeIf(String::isNotBlank)?.let { "action: $it" },
        location.takeIf(String::isNotBlank)?.let { "location: $it" },
    ).joinToString("; ")
}

@Serializable
internal data class SceneVisualCandidate(
    val name: String = "",
    val aliases: List<String> = emptyList(),
    val evidence: String = "",
    val observed: String = "",
    val assumptions: String = "",
    val stableAppearance: String = "",
    val age: String = "",
    val hairstyle: String = "",
    val hairColor: String = "",
    val makeup: String = "",
    val bodyBuild: String = "",
    val cupSize: String = "",
    val colorPalette: String = "",
    val signatureAccessory: String = "",
    val wardrobeBaseline: String = "",
    val personality: String = "",
    val relationships: String = "",
    val animeReference: String = "",
    val relationshipUpdates: List<SceneVisualRelationshipCandidate> = emptyList(),
    val gender: String = "unknown",
    val race: String = "unknown",
    val kind: String = KIND_CHARACTER,
    val wardrobe: String = "",
    val clothing: String = "",
    val expression: String = "",
    val weather: String = "",
    val lighting: String = "",
    val itemState: String = "",
    val action: String = "",
    val location: String = "",
    val customAttributes: Map<String, String> = emptyMap(),
    val timelineSummary: String = "",
    val stateChanges: String = "",
    val explicitStableUpdate: Boolean = false,
    val explicitClothingChange: Boolean = false,
)

internal const val KIND_CHARACTER = "character"
internal const val KIND_ITEM = "item"

private fun mergeProfileRelationships(old: String, fresh: String): String = listOf(old, fresh)
    .flatMap { it.split('\n', ';', '；').map(String::trim) }
    .filter(String::isNotBlank)
    .distinct()
    .joinToString("; ")

internal fun mergeVisualDesignValue(old: String, fresh: String, maxLength: Int = 320): String {
    val previous = old.trim()
    val next = fresh.trim()
    if (next.isBlank()) return previous
    if (previous.isBlank()) return next.take(maxLength)
    if (previous.contains(next, ignoreCase = true)) return previous
    if (next.contains(previous, ignoreCase = true)) return next.take(maxLength)
    return listOf(previous, next).joinToString("；").take(maxLength)
}

internal const val SCENE_VISUAL_LIMIT = 120
internal const val SCENE_VISUAL_BATCH = 6
private const val MAX_SCENE_VISUAL_STATES = 32
private fun profileGenderKnown(value: String): Boolean = value.lowercase(Locale.ROOT) in setOf("male", "female")

private val sceneNamePattern = Regex("[\\p{L}\\p{M}][\\p{L}\\p{M}\\p{N} .·'’\\-]{0,47}")
private val wordName = Regex("[A-Za-z0-9 .’'\\-]+")
private val sceneWhitespace = Regex("\\s+")

internal fun sceneVisualName(value: String): String = value.trim().replace(sceneWhitespace, " ").lowercase(Locale.ROOT)

internal fun sceneVisualMention(name: String, text: String): Boolean {
    if (name.isBlank()) return false
    return if (wordName.matches(name)) Regex("(?<![\\p{L}\\p{N}_])${Regex.escape(name)}(?![\\p{L}\\p{N}_])", RegexOption.IGNORE_CASE)
        .containsMatchIn(text) else text.contains(name, ignoreCase = true)
}

internal fun SceneVisualProfile.matches(name: String): Boolean =
    (listOf(this.name) + aliases).any { sceneVisualName(it) == sceneVisualName(name) }

/** Never infer identity by fuzzy name, pronoun, or ungrounded alias; ambiguous matches are ignored. */
internal fun mergeSceneVisualProfiles(
    previous: List<SceneVisualProfile>, candidates: List<SceneVisualCandidate>,
    chapter: Int, content: String, newId: () -> String, deepRefine: Boolean = false,
    chapterTitle: String = "第 ${chapter + 1} 章",
): List<SceneVisualProfile> {
    val profiles = previous.toMutableList()
    val globalAttributeKeys = (previous.flatMap { it.customAttributeNames + it.manualCustomAttributes.keys + it.customAttributes.keys } +
        listOf("年龄", "发型", "发色", "标准服装", "妆容", "体型", "罩杯", "专属配色", "标志配饰")).distinct().toMutableList()
    for (candidate in candidates.take(SCENE_VISUAL_BATCH)) {
        val name = candidate.name.trim()
        if (!sceneNamePattern.matches(name)) continue
        val evidence = candidate.evidence.trim()
        if (evidence.length !in 4..180 || !sceneVisualMention(name, evidence)) continue
        val start = content.indexOf(evidence)
        if (start < 0 || content.indexOf(evidence, start + 1) >= 0) continue
        val end = start + evidence.length
        val observed = candidate.observed.trim().take(320)
        val assumptions = candidate.assumptions.trim().take(320)
        val stableAppearance = candidate.stableAppearance.trim().take(800).ifBlank { candidate.observed.trim().take(800) }
        val relationshipText = listOf(
            candidate.relationships,
            candidate.relationshipUpdates.joinToString("; ") { "${it.targetName}: ${it.relationType}; ${it.summary}; attitude=${it.attitude}" },
        ).filter(String::isNotBlank).joinToString("; ")
        val gender = candidate.gender.trim().lowercase(Locale.ROOT).takeIf { it in setOf("male", "female", "unknown") } ?: "unknown"
        val race = candidate.race.trim().take(80).ifBlank { "unknown" }
        val clothingChangeEvidence = evidence.contains(Regex("换上|换成|更换|改穿|脱下|脱掉|穿回|重新穿|变装|换回")) ||
            (candidate.explicitClothingChange && evidence.contains(Regex("睡衣|外套|冬装|礼服|校服|运动服|制服|正装|泳装|工作服")))
        val dynamicState = SceneVisualState(
            chapter = chapter,
            offset = end,
            evidence = evidence,
            clothing = (candidate.clothing.ifBlank { candidate.wardrobe }).trim().take(160),
            expression = candidate.expression.trim().take(160),
            weather = candidate.weather.trim().take(160),
            lighting = candidate.lighting.trim().take(160),
            itemState = candidate.itemState.trim().take(160),
            action = candidate.action.trim().take(160),
            location = candidate.location.trim().take(160),
            explicitClothingChange = candidate.explicitClothingChange && clothingChangeEvidence,
            hasDirectClothingEvidence = candidate.clothing.isNotBlank() && evidenceHasClothing(evidence),
        )
        val hasDynamicState = dynamicState.promptText().isNotBlank()
        val timelineSummary = candidate.timelineSummary.takeUnless(::isEmptyTimelineMarker)?.trim()?.take(600)
            ?.ifBlank { null } ?: buildString {
                listOfNotNull(
                    stableAppearance.takeIf(String::isNotBlank)?.let { "appearance=$it" },
                    dynamicState.clothing.takeIf(String::isNotBlank)?.let { "clothing=$it" },
                    dynamicState.expression.takeIf(String::isNotBlank)?.let { "expression=$it" },
                    dynamicState.action.takeIf(String::isNotBlank)?.let { "action=$it" },
                    candidate.personality.takeIf(String::isNotBlank)?.let { "personality=$it" },
                    candidate.relationships.takeIf(String::isNotBlank)?.let { "relationships=$it" },
                    evidence.takeIf(String::isNotBlank)?.let { "evidence=$it" },
                ).joinToString("; ")
            }
        if (observed.isBlank() && assumptions.isBlank() && !hasDynamicState && gender == "unknown" && race == "unknown") continue
        val aliases = candidate.aliases.take(8).map(String::trim).filter {
            sceneNamePattern.matches(it) && sceneVisualName(it) != sceneVisualName(name) && sceneVisualMention(it, evidence)
        }.distinctBy(::sceneVisualName).take(4)
        candidate.customAttributes.keys.forEach { key ->
            if (key.isNotBlank() && globalAttributeKeys.none { it.equals(key, ignoreCase = true) } && globalAttributeKeys.size < 40) {
                globalAttributeKeys += key.trim()
            }
        }
        val matches = profiles.withIndex().filter { (_, profile) ->
            profile.matches(name) || aliases.any(profile::matches)
        }
        if (matches.size > 1) continue
        val existing = matches.singleOrNull()
        if (existing != null) {
            val attributeKeys = globalAttributeKeys.toList()
            val candidateWardrobe = candidate.wardrobeBaseline.ifBlank { candidate.wardrobe }.trim().take(320)
            val savedWardrobe = existing.value.wardrobeBaseline
            val userWardrobe = existing.value.manualCustomAttributes.entries.firstOrNull { it.key.equals("标准服装", ignoreCase = true) }
                ?.value?.isNotBlank() == true
            val fixedValues = mapOf(
                "年龄" to candidate.age,
                "发型" to candidate.hairstyle,
                "发色" to candidate.hairColor,
                "标准服装" to candidate.wardrobeBaseline.ifBlank { candidate.wardrobe },
                "妆容" to candidate.makeup,
                "体型" to candidate.bodyBuild,
                "罩杯" to candidate.cupSize,
                "专属配色" to candidate.colorPalette,
                "标志配饰" to candidate.signatureAccessory,
            )
            val generatedAttributes = existing.value.customAttributes + (candidate.customAttributes + fixedValues).entries.mapNotNull { (name, value) ->
                val key = attributeKeys.firstOrNull { it.equals(name, ignoreCase = true) } ?: return@mapNotNull null
                value.trim().takeIf { it.isNotBlank() && !it.equals("not established", ignoreCase = true) && it != "未能从文本确定" }
                    ?.let { key to it.take(240) }
            }.toMap()
            val profile = existing.value.copy(
                gender = if (profileGenderKnown(existing.value.gender)) existing.value.gender else gender,
                race = if (existing.value.race != "unknown") existing.value.race else race,
                age = existing.value.age.ifBlank { candidate.age.trim().take(80) },
                hairstyle = mergeVisualDesignValue(existing.value.hairstyle, candidate.hairstyle, 160),
                hairColor = mergeVisualDesignValue(existing.value.hairColor, candidate.hairColor, 120),
                makeup = mergeVisualDesignValue(existing.value.makeup, candidate.makeup, 200),
                bodyBuild = mergeVisualDesignValue(existing.value.bodyBuild, candidate.bodyBuild, 200),
                cupSize = mergeVisualDesignValue(existing.value.cupSize, candidate.cupSize, 60),
                colorPalette = mergeVisualDesignValue(existing.value.colorPalette, candidate.colorPalette, 140),
                signatureAccessory = mergeVisualDesignValue(existing.value.signatureAccessory, candidate.signatureAccessory, 200),
                wardrobeBaseline = when {
                    savedWardrobe.isBlank() -> candidateWardrobe
                    deepRefine && !userWardrobe && candidateWardrobe.length > savedWardrobe.length -> candidateWardrobe
                    else -> savedWardrobe
                },
                personality = mergeProfileNotes(existing.value.personality, candidate.personality),
                relationships = mergeProfileRelationships(existing.value.relationships, relationshipText),
                animeReference = existing.value.animeReference.ifBlank { candidate.animeReference.trim().take(240) },
                customAttributes = generatedAttributes,
            )
            // Manual prompt/appearance fields are preserved below; timeline and evidence-backed
            // dynamic state can still be extended when the user asks AI to analyze a new chapter.
            if (!profile.visibleAt(chapter, end)) continue
            val inferredChanges = inferSceneStateChanges(existing.value.dynamicStates, dynamicState, relationshipText)
            val stateChanges = candidate.stateChanges.takeUnless(::isEmptyTimelineMarker)?.trim()?.take(600)
                ?.ifBlank { null } ?: inferredChanges
            val decision = when {
                stateChanges.contains("->") || stateChanges.contains("→") -> ContinuityDecision.CHANGE
                stateChanges.isBlank() || isEmptyTimelineMarker(stateChanges) -> ContinuityDecision.KEEP
                else -> ContinuityDecision.UNKNOWN
            }
            val timeline = if (timelineSummary.isNotBlank() || stateChanges.isNotBlank()) {
                (profile.timeline.filterNot { it.chapter == chapter } + SceneVisualTimelineEntry(
                    chapter = chapter,
                    chapterTitle = chapterTitle,
                    summary = timelineSummary,
                    evidence = evidence,
                    stateChanges = stateChanges,
                    season = dynamicState.weather,
                    location = dynamicState.location,
                    peoplePositions = dynamicState.action,
                    eventStatus = "scene state updated",
                    decision = decision,
                )).takeLast(MAX_SCENE_VISUAL_STATES)
            } else profile.timeline
            val enrichment = if (profile.observed.isBlank() && observed.isNotBlank() && profile.enrichment == null) {
                SceneVisualObservation(observed, chapter, end, evidence)
            } else profile.enrichment
            val states = if (hasDynamicState) {
                (profile.dynamicStates.filterNot { it.chapter == chapter && it.offset == end } + dynamicState)
                    .sortedWith(compareBy<SceneVisualState> { it.chapter }.thenBy { it.offset })
                    .takeLast(MAX_SCENE_VISUAL_STATES)
            } else profile.dynamicStates
            val stableUpdates = if (candidate.explicitStableUpdate && observed.isNotBlank()) {
                (profile.stableUpdates.filterNot { it.chapter == chapter && it.offset == end } +
                    SceneVisualObservation(observed, chapter, end, evidence))
                    .sortedWith(compareBy<SceneVisualObservation> { it.chapter }.thenBy { it.offset })
                    .takeLast(MAX_SCENE_VISUAL_STATES)
            } else profile.stableUpdates
            if (profile.gender != existing.value.gender || profile.race != existing.value.race ||
                profile.age != existing.value.age || profile.hairstyle != existing.value.hairstyle ||
                profile.hairColor != existing.value.hairColor || profile.wardrobeBaseline != existing.value.wardrobeBaseline ||
                profile.personality != existing.value.personality || profile.relationships != existing.value.relationships ||
                profile.animeReference != existing.value.animeReference ||
                profile.customAttributes != existing.value.customAttributes || enrichment != profile.enrichment || states != profile.dynamicStates || stableUpdates != profile.stableUpdates || timeline != profile.timeline) {
                val refinedAppearance = when {
                    profile.manualAppearance?.isNotBlank() == true -> profile.stableAppearance
                    profile.stableAppearance.isBlank() -> stableAppearance
                    deepRefine && stableAppearance.length > profile.stableAppearance.length -> stableAppearance
                    else -> profile.stableAppearance
                }
                profiles[existing.index] = profile.copy(
                    enrichment = enrichment,
                    dynamicStates = states,
                    stableUpdates = stableUpdates,
                    timeline = timeline,
                    stableAppearance = if (profile.manualAppearance.isNullOrBlank())
                        mergeVisualDesignValue(profile.stableAppearance, stableAppearance, 800)
                    else refinedAppearance,
                    race = profile.race,
                )
            }
            continue
        }
        if (profiles.size >= SCENE_VISUAL_LIMIT) continue
        val kind = if (candidate.kind.trim().lowercase(Locale.ROOT) == KIND_ITEM) KIND_ITEM else KIND_CHARACTER
        val stateChanges = candidate.stateChanges.takeUnless(::isEmptyTimelineMarker)?.trim()?.take(600).orEmpty()
            .ifBlank { inferSceneStateChanges(emptyList(), dynamicState, relationshipText) }
        val timeline = listOf(SceneVisualTimelineEntry(
            chapter = chapter,
            chapterTitle = chapterTitle,
            summary = timelineSummary,
            evidence = evidence,
            stateChanges = stateChanges,
            season = dynamicState.weather,
            location = dynamicState.location,
            peoplePositions = dynamicState.action,
            eventStatus = "scene state established",
            decision = if (stateChanges.isNotBlank()) ContinuityDecision.CHANGE else ContinuityDecision.UNKNOWN,
        )).takeIf { timelineSummary.isNotBlank() || stateChanges.isNotBlank() }.orEmpty()
        val globalKeys = globalAttributeKeys.toList().take(40)
        val generatedAttributes = (candidate.customAttributes + mapOf(
            "年龄" to candidate.age,
            "发型" to candidate.hairstyle,
            "发色" to candidate.hairColor,
            "标准服装" to candidate.wardrobeBaseline.ifBlank { candidate.wardrobe },
            "妆容" to candidate.makeup,
            "体型" to candidate.bodyBuild,
            "罩杯" to candidate.cupSize,
            "专属配色" to candidate.colorPalette,
            "标志配饰" to candidate.signatureAccessory,
        )).entries.filter { (name, value) ->
            name in globalKeys && value.isNotBlank()
        }.associate { it.key to it.value.trim().take(240) }
        profiles += SceneVisualProfile(
            newId(), name, aliases, chapter, start, evidence, end,
            observed = observed,
            stableAppearance = stableAppearance,
            age = candidate.age.trim().take(80),
            hairstyle = candidate.hairstyle.trim().take(120),
            hairColor = candidate.hairColor.trim().take(80),
            makeup = candidate.makeup.trim().take(160),
            bodyBuild = candidate.bodyBuild.trim().take(160),
            cupSize = candidate.cupSize.trim().take(40),
            colorPalette = candidate.colorPalette.trim().take(100),
            signatureAccessory = candidate.signatureAccessory.trim().take(160),
            gender = gender,
            race = race,
            timeline = timeline,
            assumptions = assumptions,
            dynamicStates = listOf(dynamicState).takeIf { hasDynamicState }.orEmpty(),
            stableUpdates = listOf(SceneVisualObservation(observed, chapter, end, evidence))
                .takeIf { candidate.explicitStableUpdate && observed.isNotBlank() }.orEmpty(),
            kind = kind,
            wardrobe = candidate.wardrobe.trim().take(160),
            wardrobeBaseline = candidate.wardrobeBaseline.ifBlank { candidate.wardrobe }.trim().take(320),
            personality = candidate.personality.trim().take(600),
            relationships = relationshipText.trim().take(1000),
            animeReference = candidate.animeReference.trim().take(240),
            customAttributeNames = globalKeys,
            customAttributes = generatedAttributes,
        )
    }
    val normalizedKeys = globalAttributeKeys.toList().take(40)
    return profiles.map { profile ->
        if (profile.customAttributeNames == normalizedKeys) profile
        else profile.copy(customAttributeNames = normalizedKeys)
    }
}

private fun mergeProfileNotes(old: String, fresh: String): String = listOf(old, fresh)
    .flatMap { it.split('\n', ';', '；').map(String::trim) }
    .filter(String::isNotBlank)
    .distinct()
    .joinToString("; ")

private fun isEmptyTimelineMarker(value: String): Boolean = value.trim().lowercase(Locale.ROOT) in
    setOf("", "none", "n/a", "no change", "no changes", "no significant appearance changes", "未提及", "无变化")

private fun evidenceHasClothing(value: String): Boolean = Regex(
    "穿着|穿上|穿了|身着|身穿|外面套|套着|披着|吊带|连衣裙|开衫|短袖|长袖|长裤|短裤|裙子|裤子|上衣|大衣|外套|衬衫|西装|夹克|风衣|针织衫|卫衣|wearing|wore|wears|dressed in",
    RegexOption.IGNORE_CASE,
).containsMatchIn(value)

private fun inferSceneStateChanges(
    previous: List<SceneVisualState>,
    current: SceneVisualState,
    relationships: String,
): String = buildList {
    val latest = previous.maxWithOrNull(compareBy<SceneVisualState> { it.chapter }.thenBy { it.offset })
    fun transition(label: String, before: String, after: String) {
        if (after.isNotBlank() && after != before) add("$label: ${before.ifBlank { "not previously established" }} -> $after")
    }
    transition("clothing", latest?.clothing.orEmpty(), current.clothing)
    transition("expression", latest?.expression.orEmpty(), current.expression)
    transition("action", latest?.action.orEmpty(), current.action)
    if (relationships.isNotBlank()) add("relationships/stance observed: $relationships")
    if (isEmpty()) add("Current appearance state established from chapter evidence")
}.joinToString("; ").take(600)
