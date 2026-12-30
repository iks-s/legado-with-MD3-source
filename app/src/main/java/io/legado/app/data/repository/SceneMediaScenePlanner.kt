package io.legado.app.data.repository

import io.legado.app.data.repository.ai.SceneMediaIssue
import io.legado.app.data.repository.ai.SceneMediaLocalException
import io.legado.app.domain.model.SceneMediaPlan
import io.legado.app.domain.model.SceneMediaComposition
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val SCENE_COMPOSITION_RULES = """
    Scene-analysis contract (request one): verify the selected excerpt and return concise structured composition facts: scene setting and exact location; time, day phase and visible weather; lighting and atmosphere; camera angle, framing and depth; foreground/midground/background layout; exact characters and their left/center/right positions; body orientation, complete pose, hands, feet, gaze and action; mood and relevant props. Also return eventContext, continuityScope and wardrobeEvidence: identify whether this is morning home, leaving home, pre-game, on-field, post-game, formal evening or another activity phase, and quote direct clothing evidence. A time/place/event change is only a wardrobe-change candidate; do not claim a change without direct evidence or a clearly described complete outfit for the new activity. Put each fact into its matching structured field. Leave unknown facts empty. Never invent characters, traits, props, weather, location, pose or relationships. Keep prompt as a short scene summary only, not the finished image prompt; the next request will compose the final positive and negative prompts after profile updates. Preserve confirmed character appearance across chapters.
"""

/** Selection priorities are independent of the user's composition/style instructions. */
internal const val SCENE_SELECTION_RULES = io.legado.app.domain.model.DEFAULT_SCENE_SELECTION_PROMPT

@Serializable
private data class SceneCandidates(val scenes: List<SceneCandidate>)

@Serializable
private data class SceneCandidate(
    val anchor: String = "",
    val characters: List<String> = emptyList(),
    val prompt: String,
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
    val narrativeImpact: Int = 0,
    val visualClarity: Int = 0,
)

private val sceneCandidateJson = Json { ignoreUnknownKeys = true }

/** Anchor bounds; longer quotes are cut, shorter paraphrases fall back to a shared run. */
private const val MAX_ANCHOR_CHARS = 100
private const val MIN_SEED_CHARS = 12

/** Verify against original text before ranking; an invented high-scoring scene is never accepted. */
internal fun decodeSceneMediaPlans(
    response: String,
    chapter: String,
    limit: Int,
    allowShortAnchors: Boolean = false,
): List<SceneMediaPlan> {
    val body = extractSceneJsonObject(response)
    val scenes = sceneCandidateJson.decodeFromString<SceneCandidates>(body).scenes
    fun normalize(value: String) = value.filter(Char::isLetterOrDigit).map(Char::lowercaseChar).joinToString("")
    val normalizedChapter = normalize(chapter)
    val positions = chapter.indices.filter { chapter[it].isLetterOrDigit() }
    val minAnchor = if (allowShortAnchors) 1 else 4
    fun exactAt(offset: Int, length: Int): String? {
        if (length <= 0 || offset !in positions.indices) return null
        val end = offset + length - 1
        if (end !in positions.indices) return null
        val exact = chapter.substring(positions[offset], positions[end] + 1)
        return exact.takeIf { it.length <= MAX_ANCHOR_CHARS && '\n' !in it }
    }
    /** Models often wrap an otherwise valid quote in quotes or trailing ellipses. */
    fun variants(value: String): List<String> {
        val trimmed = value.trim()
        return buildList {
            add(trimmed)
            add(trimmed.trim('"', '\'', '“', '”', '「', '」', '『', '』', '`', ' '))
            add(trimmed.trimEnd('…', '.', '。', '、', '，', ',', ';', '；', ':', '：', ' '))
            add(trimmed.trim('"', '\'', '“', '”', '「', '」', '『', '』', '`', ' ')
                .trimEnd('…', '.', '。', '、', '，', ',', ';', '；', ':', '：', ' '))
        }.filter(String::isNotBlank).distinct()
    }
    /**
     * Last-resort recovery: locate any shared run of original text and return the longest one.
     * This is what keeps a paraphrased anchor from failing the whole chapter.
     */
    fun sharedSpan(value: String): String? {
        val normalized = normalize(value)
        if (normalized.length < MIN_SEED_CHARS) return null
        var best: String? = null
        for (start in 0..(normalized.length - MIN_SEED_CHARS)) {
            val seed = normalized.substring(start, start + MIN_SEED_CHARS)
            val offset = normalizedChapter.indexOf(seed)
            if (offset < 0) continue
            var length = MIN_SEED_CHARS
            while (length < MAX_ANCHOR_CHARS && start + length < normalized.length &&
                offset + length < normalizedChapter.length &&
                normalized[start + length] == normalizedChapter[offset + length]) length++
            val exact = exactAt(offset, length) ?: continue
            val exactNormalized = normalize(exact)
            if (normalizedChapter.indexOf(exactNormalized, offset + 1) >= 0) continue
            if (exact.length > (best?.length ?: 0)) best = exact
        }
        return best
    }
    fun verifiedAnchor(value: String): String? {
        for (candidate in variants(value)) {
            if (candidate.length < minAnchor) continue
            if (candidate.length <= MAX_ANCHOR_CHARS && '\n' !in candidate) {
                val start = chapter.indexOf(candidate)
                // Repeated evidence cannot identify which occurrence the model intended.
                if (start >= 0 && chapter.indexOf(candidate, start + 1) < 0) return candidate
            }
            val normalized = normalize(candidate)
            if (normalized.length < minAnchor) continue
            val start = normalizedChapter.indexOf(normalized)
            if (start >= 0 && normalizedChapter.indexOf(normalized, start + 1) < 0) {
                exactAt(start, normalized.length)?.let { return it }
            }
        }
        return sharedSpan(value)
    }
    fun promptAnchor(prompt: String): String? = sharedSpan(prompt)
    val valid = scenes.mapNotNull { scene ->
        val prompt = scene.prompt.trim().take(1800)
        if (prompt.isBlank()) return@mapNotNull null
        val anchor = verifiedAnchor(scene.anchor) ?: promptAnchor(prompt) ?: return@mapNotNull null
        val groundedCharacters = scene.characters.filter { name ->
            name.isNotBlank() && (chapter.contains(name) || normalizedChapter.contains(normalize(name)))
        }.distinct().take(8)
        scene.copy(anchor = anchor, prompt = prompt, characters = groundedCharacters,
            narrativeImpact = scene.narrativeImpact.coerceIn(0, 10), visualClarity = scene.visualClarity.coerceIn(0, 10))
    }.distinctBy { it.anchor }
    // Preserve legacy unscored output and explicit paragraph selection. Automatic scored output
    // must not spend an image slot on an undrawable scene just because its region is otherwise empty.
    val scored = valid.any { it.narrativeImpact > 0 || it.visualClarity > 0 }
    val drawable = if (scored && !allowShortAnchors) {
        // A model's confidence score is advisory. Never turn a chapter into an empty
        // generation task merely because every otherwise-valid candidate scored below 5.
        valid.filter { it.visualClarity >= 5 }.ifEmpty { valid }
    } else valid
    val ranked = if (scored) drawable.sortedWith(
        compareByDescending<SceneCandidate> { it.visualClarity >= 5 }
            .thenByDescending { it.narrativeImpact }.thenByDescending { it.visualClarity },
    ) else drawable
    val bucketCount = limit.coerceIn(1, 3)
    // Use the verified anchor START, never its end or the model's response order.
    // A missing region stays empty rather than consuming another region's paid image slot.
    val selected = ranked.distinctBy { scene ->
        (chapter.indexOf(scene.anchor).toLong() * bucketCount / chapter.length.coerceAtLeast(1)).toInt()
    }
    val plans = selected.map { scene ->
        SceneMediaPlan(
            anchor = scene.anchor,
            characters = scene.characters,
            prompt = scene.prompt,
            anchorOffset = chapter.indexOf(scene.anchor) + scene.anchor.length,
            composition = SceneMediaComposition(
                setting = scene.setting,
                location = scene.location,
                time = scene.time,
                weather = scene.weather,
                lighting = scene.lighting,
                camera = scene.camera,
                framing = scene.framing,
                layout = scene.layout,
                characterPositions = scene.characterPositions,
                action = scene.action,
                mood = scene.mood,
                dayPhase = scene.dayPhase,
                eventContext = scene.eventContext,
                wardrobeEvidence = scene.wardrobeEvidence,
                continuityScope = scene.continuityScope,
            ),
        )
    }.sortedBy { chapter.indexOf(it.anchor) }
    if (plans.isEmpty()) throw SceneMediaLocalException(
        if (valid.isEmpty() && scenes.any { it.prompt.isNotBlank() }) SceneMediaIssue.SCENE_ANCHOR else SceneMediaIssue.SCENE_EMPTY,
    )
    return plans
}

/** Extract the first balanced JSON object while ignoring braces inside JSON strings. */
internal fun extractSceneJsonObject(response: String): String {
    val text = response.trim()
    var start = -1
    var depth = 0
    var inString = false
    var escaped = false
    for (index in text.indices) {
        val char = text[index]
        if (inString) {
            if (escaped) escaped = false
            else if (char == '\\') escaped = true
            else if (char == '"') inString = false
            continue
        }
        if (char == '"') {
            inString = true
            continue
        }
        if (char == '{') {
            if (depth == 0) start = index
            depth++
        } else if (char == '}' && depth > 0) {
            depth--
            if (depth == 0 && start >= 0) return text.substring(start, index + 1)
        }
    }
    throw IllegalArgumentException("AI response has no complete JSON object")
}
