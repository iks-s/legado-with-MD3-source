package io.legado.app.data.repository

import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import io.legado.app.domain.model.SceneMediaBookSettings
import io.legado.app.domain.model.SceneMediaPresetCategory
import io.legado.app.domain.model.SceneMediaPromptTarget
import io.legado.app.domain.model.SceneMediaSettings
import io.legado.app.domain.model.SceneVisualProfile
import io.legado.app.domain.model.SceneVisualState
import io.legado.app.domain.model.SCENE_VISUAL_LIMIT

internal fun scenePromptSettingsSnapshot(
    settings: SceneMediaSettings,
    bookUrl: String,
    profiles: List<SceneVisualProfile>,
): Map<String, Any?> {
    val book = settings.bookSettings[bookUrl]
    return mapOf(
        "global" to mapOf(
            "style" to settings.style,
            "positivePrompt" to settings.positivePrompt,
            "negativePrompt" to settings.negativePrompt,
            "contentGuard" to settings.contentGuard,
            "characterPrompt" to settings.characterPrompt,
            "useCharacterProfiles" to settings.useCharacterProfiles,
            "useCharacterReferences" to settings.useCharacterReferences,
            "autoVisualProfiles" to settings.autoVisualProfiles,
            "sceneSelectionPrompt" to settings.sceneSelectionPrompt,
        ),
        "bookOverrides" to mapOf(
            "style" to book?.style,
            "characterPrompt" to book?.characterPrompt,
            "useCharacterProfiles" to book?.useCharacterProfiles,
            "useCharacterReferences" to book?.useCharacterReferences,
            "autoVisualProfiles" to book?.autoVisualProfiles,
        ),
        "presets" to settings.presets.map {
            mapOf("id" to it.id, "category" to it.category.name, "name" to it.name, "text" to it.text,
                "enabled" to it.enabled, "target" to it.target.name)
        },
        "visualProfiles" to profiles.map { profile ->
            mapOf(
                "id" to profile.id,
                "name" to profile.name,
                "aliases" to profile.aliases,
                "kind" to profile.kind,
                "gender" to profile.gender,
                "race" to (profile.manualRace ?: profile.race),
                "gender" to (profile.manualGender ?: profile.gender),
                "animeReference" to profile.manualAnimeReference,
                "firstChapter" to profile.firstChapter,
                "manualAppearance" to profile.manualAppearance,
                "manualPrompt" to profile.manualPrompt,
                "manualState" to profile.manualState?.let { state ->
                    mapOf("clothing" to state.clothing, "expression" to state.expression,
                        "weather" to state.weather, "lighting" to state.lighting, "itemState" to state.itemState)
                },
            )
        },
        "profileEditSemantics" to "manualAppearance/manualRace/manualState nullable resets to the generated profile; manualPrompt nullable restores the generated prompt; source identity, evidence, assumptions and model observations are read-only",
        "storageSemantics" to "Settings and profile files are saved independently; no cross-store atomicity is promised",
        "profilePatchLimits" to mapOf("patchesPerCall" to 120),
    )
}

internal fun JsonObject.scenePromptText(name: String): String? {
    if (!has(name)) return null
    val element = get(name)
    if (element == null || element is JsonNull) return null
    require(element.isJsonPrimitive && element.asJsonPrimitive.isString) { "$name must be a string or null" }
    return element.asString
}

internal fun applyScenePromptSettingsPatch(
    before: SceneMediaSettings,
    bookUrl: String,
    args: JsonObject,
    currentBookUrl: String = bookUrl,
): SceneMediaSettings {
    val allowed = setOf("bookUrl", "bookName", "bookAuthor", "style", "positivePrompt", "negativePrompt", "contentGuard",
        "characterPrompt", "bookCharacterPrompt", "useCharacterProfiles", "useCharacterReferences",
        "autoVisualProfiles", "presetUpdates", "deletePresetIds", "presetId", "presetText", "sceneSelectionPrompt",
        "visualProfilePatches")
    require(args.keySet().all { it in allowed }) { "unknown scene settings field" }
    fun text(key: String, old: String): String = when {
        !args.has(key) -> old
        args.get(key) is JsonNull -> ""
        else -> args.scenePromptText(key) ?: ""
    }
    fun nullableText(key: String, old: String?): String? = if (!args.has(key)) old else args.scenePromptText(key)
    fun nullableBoolean(key: String, old: Boolean?): Boolean? {
        if (!args.has(key)) return old
        val value = args.get(key)
        if (value is JsonNull) return null
        require(value.isJsonPrimitive && value.asJsonPrimitive.isBoolean) { "$key must be boolean or null" }
        return value.asBoolean
    }
    var presets = before.presets
    val updates = args.get("presetUpdates")
    if (updates != null) {
        require(updates.isJsonArray) { "presetUpdates must be an array" }
        val ids = mutableSetOf<String>()
        val entries = updates.asJsonArray.map { element ->
            require(element.isJsonObject) { "preset update must be an object" }
            val patch = element.asJsonObject
            require(patch.keySet().all { it in setOf("id", "name", "text", "enabled", "target") }) { "unknown preset property" }
            val id = requiredString(patch, "id")
            require(ids.add(id)) { "duplicate preset id" }
            val index = presets.indexOfFirst { it.id == id }
            require(index >= 0) { "unknown preset id" }
            val current = presets[index]
            fun patchText(key: String, old: String): String = if (!patch.has(key)) old else {
                val v = patch.get(key)
                if (v is JsonNull) "" else strictString(v, key)
            }
            fun patchBool(key: String, old: Boolean): Boolean = if (!patch.has(key)) old else {
                val v = patch.get(key)
                require(v.isJsonPrimitive && v.asJsonPrimitive.isBoolean) { "$key must be boolean" }
                v.asBoolean
            }
            val target = if (!patch.has("target")) current.target else {
                val raw = strictString(patch.get("target"), "target")
                runCatching { SceneMediaPromptTarget.valueOf(raw) }.getOrElse { throw IllegalArgumentException("invalid target") }
            }
            current.copy(name = patchText("name", current.name), text = patchText("text", current.text),
                enabled = patchBool("enabled", current.enabled), target = target)
        }
        entries.forEach { updated -> presets = presets.map { if (it.id == updated.id) updated else it } }
    }
    val deletions = args.get("deletePresetIds")
    if (deletions != null) {
        require(deletions.isJsonArray) { "deletePresetIds must be an array" }
        val ids = deletions.asJsonArray.map { strictString(it, "deletePresetIds") }
        require(ids.distinct().size == ids.size) { "duplicate preset deletion" }
        require(ids.all { id -> presets.any { it.id == id } }) { "unknown preset id" }
        presets = presets.filterNot { it.id in ids }
    }
    if (args.has("presetId") || args.has("presetText")) {
        val id = args.scenePromptText("presetId")?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("presetId is required")
        require(presets.any { it.id == id }) { "unknown preset id" }
        if (args.has("presetText")) {
            val text = args.scenePromptText("presetText") ?: ""
            presets = presets.map { if (it.id == id) it.copy(text = text) else it }
        }
    }
    val currentBook = before.bookSettings[currentBookUrl] ?: SceneMediaBookSettings()
    val updatedBook = currentBook.copy(
        style = if (args.has("style")) nullableText("style", currentBook.style) else currentBook.style,
        characterPrompt = if (args.has("bookCharacterPrompt")) nullableText("bookCharacterPrompt", currentBook.characterPrompt) else currentBook.characterPrompt,
        useCharacterProfiles = if (args.has("useCharacterProfiles")) nullableBoolean("useCharacterProfiles", currentBook.useCharacterProfiles) else currentBook.useCharacterProfiles,
        useCharacterReferences = if (args.has("useCharacterReferences")) nullableBoolean("useCharacterReferences", currentBook.useCharacterReferences) else currentBook.useCharacterReferences,
        autoVisualProfiles = if (args.has("autoVisualProfiles")) nullableBoolean("autoVisualProfiles", currentBook.autoVisualProfiles) else currentBook.autoVisualProfiles,
    )
    val books = (before.bookSettings - currentBookUrl + if (updatedBook == SceneMediaBookSettings()) emptyMap() else mapOf(currentBookUrl to updatedBook))
    return before.copy(
        positivePrompt = text("positivePrompt", before.positivePrompt),
        negativePrompt = text("negativePrompt", before.negativePrompt),
        contentGuard = text("contentGuard", before.contentGuard),
        characterPrompt = text("characterPrompt", before.characterPrompt),
        sceneSelectionPrompt = text("sceneSelectionPrompt", before.sceneSelectionPrompt),
        presets = presets,
        bookSettings = books,
    ).let { intermediate ->
        // `style` is book-scoped in the scene settings editor and null restores global inheritance.
        intermediate.copy(bookSettings = books, style = before.style)
    }
}

internal fun applyVisualProfilePatches(
    profiles: List<SceneVisualProfile>,
    args: JsonObject,
    currentProfiles: List<SceneVisualProfile> = profiles,
): List<SceneVisualProfile> {
    val patches = args.get("visualProfilePatches") ?: return currentProfiles
    require(patches.isJsonArray && patches.asJsonArray.size() <= SCENE_VISUAL_LIMIT) { "visualProfilePatches exceeds limit" }
    val ids = mutableSetOf<String>()
    val result = currentProfiles.toMutableList()
    for (element in patches.asJsonArray) {
        require(element.isJsonObject) { "profile patch must be an object" }
        val patch = element.asJsonObject
        require(patch.keySet().all { it in setOf("id", "manualAppearance", "manualRace", "manualGender", "manualAnimeReference", "manualPrompt", "manualState") }) { "profile field is read-only or unknown" }
        val id = requiredString(patch, "id")
        require(ids.add(id)) { "duplicate profile id" }
        val originalIndex = profiles.indexOfFirst { it.id == id }
        require(originalIndex >= 0) { "unknown profile id" }
        val index = result.indexOfFirst { it.id == id }
        require(index >= 0) { "visual profile set changed during update" }
        val profile = result[index]
        fun manualText(key: String, old: String?): String? {
            if (!patch.has(key)) return old
            val v = patch.get(key)
            if (v is JsonNull) return null
            val value = strictString(v, key).trim()
            require(value.length <= 320) { "$key exceeds 320 characters" }
            return value.ifEmpty { null }
        }
        var state = profile.manualState
        if (patch.has("manualState")) {
            val stateElement = patch.get("manualState")
            state = if (stateElement is JsonNull) null else {
                require(stateElement.isJsonObject) { "manualState must be object or null" }
                val statePatch = stateElement.asJsonObject
                val keys = setOf("clothing", "expression", "weather", "lighting", "itemState")
                require(statePatch.keySet().all { it in keys }) { "manualState contains read-only field" }
                val previous = state ?: SceneVisualState(profile.firstChapter, profile.firstOffset, profile.evidence)
                fun part(key: String, old: String): String {
                    if (!statePatch.has(key)) return old
                    val value = strictString(statePatch.get(key), key).trim()
                    require(value.length <= 320) { "$key exceeds 320 characters" }
                    return value
                }
                previous.copy(clothing = part("clothing", previous.clothing), expression = part("expression", previous.expression),
                    weather = part("weather", previous.weather), lighting = part("lighting", previous.lighting), itemState = part("itemState", previous.itemState))
                    .takeIf { listOf(it.clothing, it.expression, it.weather, it.lighting, it.itemState).any(String::isNotEmpty) }
            }
        }
        result[index] = profile.copy(
            manualAppearance = manualText("manualAppearance", profile.manualAppearance),
            manualRace = manualText("manualRace", profile.manualRace)?.take(80),
            manualGender = manualText("manualGender", profile.manualGender)?.lowercase()?.takeIf { it in setOf("male", "female", "unknown") },
            manualAnimeReference = manualText("manualAnimeReference", profile.manualAnimeReference)?.take(160),
            manualPrompt = manualText("manualPrompt", profile.manualPrompt),
            manualState = state,
        )
    }
    return result
}

private fun requiredString(obj: JsonObject, key: String): String {
    require(obj.has(key)) { "$key is required" }
    return strictString(obj.get(key), key).also { require(it.isNotBlank()) { "$key cannot be blank" } }
}

private fun strictString(value: JsonElement, field: String): String {
    require(value.isJsonPrimitive && value.asJsonPrimitive.isString) { "$field must be a string" }
    return value.asString
}
