package io.legado.app.data.repository

import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import io.legado.app.domain.model.SceneMediaBookSettings
import io.legado.app.domain.model.SceneMediaKind
import io.legado.app.domain.model.SceneMediaPlacement
import io.legado.app.domain.model.SceneMediaPreset
import io.legado.app.domain.model.SceneMediaPresetCategory
import io.legado.app.domain.model.SceneMediaPresetEntry
import io.legado.app.domain.model.SceneMediaPromptFormat
import io.legado.app.domain.model.normalizeImageSize
import io.legado.app.domain.model.SceneMediaPromptTarget
import io.legado.app.domain.model.SceneMediaSettings
import io.legado.app.domain.model.SceneVisualProfile
import io.legado.app.domain.model.SceneVisualState
import io.legado.app.domain.model.SCENE_VISUAL_LIMIT
import java.util.UUID

internal fun scenePromptSettingsSnapshot(
    settings: SceneMediaSettings,
    bookUrl: String,
    profiles: List<SceneVisualProfile>,
): Map<String, Any?> {
    val book = settings.bookSettings[bookUrl]
    return mapOf(
        "global" to mapOf(
            "enabled" to settings.enabled,
            "lookahead" to settings.lookahead,
            "imageConcurrency" to settings.imageConcurrency,
            "poseRecipeId" to settings.poseRecipeId,
            "costumeRecipeId" to settings.costumeRecipeId,
            "portraitRecipeId" to settings.portraitRecipeId,
            "characterRecipeId" to settings.characterRecipeId,
            "modelId" to settings.modelId,
            "textModelId" to settings.textModelId,
            "kind" to settings.kind.name,
            "preset" to settings.preset.name,
            "placement" to settings.placement.name,
            "sceneLimit" to settings.sceneLimit,
            "promptFormat" to settings.promptFormat.name,
            "imageTimeoutSeconds" to settings.imageTimeoutSeconds,
            "imageAspectRatio" to settings.imageAspectRatio,
            "imageSize" to settings.imageSize,
            "imageSeed" to settings.imageSeed,
            "style" to settings.style,
            "positivePrompt" to settings.positivePrompt,
            "negativePrompt" to settings.negativePrompt,
            "contentGuard" to settings.contentGuard,
            "characterPrompt" to settings.characterPrompt,
            "useCharacterProfiles" to settings.useCharacterProfiles,
            "useCharacterReferences" to settings.useCharacterReferences,
            "autoVisualProfiles" to settings.autoVisualProfiles,
            "sceneSelectionPrompt" to settings.sceneSelectionPrompt,
            "worldStyleGenerationPrompt" to settings.worldStyleGenerationPrompt,
            "compositionPrompt" to settings.compositionPrompt,
            "deepVisualEnabled" to settings.deepVisualEnabled,
            "deepVisualModelId" to settings.deepVisualModelId,
            "deepVisualIntervalChapters" to settings.deepVisualIntervalChapters,
            "deepVisualWindowChapters" to settings.deepVisualWindowChapters,
            "deepVisualPrompt" to settings.deepVisualPrompt,
        ),
        "bookOverrides" to mapOf(
            "style" to book?.style,
            "characterPrompt" to book?.characterPrompt,
            "useCharacterProfiles" to book?.useCharacterProfiles,
            "useCharacterReferences" to book?.useCharacterReferences,
            "autoVisualProfiles" to book?.autoVisualProfiles,
        ),
        "presetCatalog" to settings.presets.map {
            mapOf("id" to it.id, "category" to it.category.name, "name" to it.name,
                "enabled" to it.enabled, "target" to it.target.name, "request" to it.request.name,
                "textLength" to it.text.length)
        },
        "presetRequestMap" to settings.presets.filter { it.enabled }.groupBy { it.request.name }
            .mapValues { (_, entries) -> entries.map { mapOf("id" to it.id, "name" to it.name, "category" to it.category.name) } },
        "profileCatalog" to profiles.map { profile ->
            mapOf(
                "id" to profile.id,
                "name" to profile.name,
                "aliases" to profile.aliases,
                "kind" to profile.kind,
                "gender" to (profile.manualGender ?: profile.gender),
                "firstChapter" to profile.firstChapter,
                "hasManualAppearance" to (profile.manualAppearance != null),
                "hasManualPrompt" to (profile.manualPrompt != null),
                "attributeCount" to (profile.customAttributeNames + profile.customAttributes.keys + profile.manualCustomAttributes.keys).distinct().size,
            )
        },
        "profileEditSemantics" to "manualAppearance/manualRace/manualGender/manualAnimeReference/manualState/customAttributes are editable visual archive fields; manualPrompt nullable restores the generated prompt; source identity, evidence and model observations are read-only",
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
    val allowed = setOf("bookUrl", "bookName", "bookAuthor", "enabled", "lookahead", "imageConcurrency", "poseRecipeId", "costumeRecipeId", "portraitRecipeId", "characterRecipeId", "modelId", "textModelId", "kind", "preset", "placement", "sceneLimit", "promptFormat", "imageTimeoutSeconds", "imageAspectRatio", "imageSize", "imageSeed", "style", "positivePrompt", "negativePrompt", "contentGuard",
        "characterPrompt", "bookCharacterPrompt", "useCharacterProfiles", "useCharacterReferences",
        "autoVisualProfiles", "presetAdds", "presetUpdates", "deletePresetIds", "presetId", "presetText", "sceneSelectionPrompt",
        "worldStyleGenerationPrompt", "compositionPrompt", "deepVisualEnabled", "deepVisualModelId", "deepVisualIntervalChapters",
        "deepVisualWindowChapters", "deepVisualPrompt", "visualProfilePatches", "presetName")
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
    fun intValue(key: String, old: Int, range: IntRange): Int {
        if (!args.has(key)) return old
        val value = args.get(key)
        require(value.isJsonPrimitive && value.asJsonPrimitive.isNumber) { "$key must be integer" }
        return value.asInt.also { require(it in range) { "$key out of range" } }
    }
    fun enumValue(key: String, old: String, values: List<String>): String {
        if (!args.has(key)) return old
        val value = args.scenePromptText(key)?.trim().orEmpty()
        require(value in values) { "$key has an unsupported value" }
        return value
    }
    fun seedValue(): Long? {
        if (!args.has("imageSeed")) return before.imageSeed
        val value = args.get("imageSeed")
        if (value is JsonNull) return null
        require(value.isJsonPrimitive && value.asJsonPrimitive.isNumber) { "imageSeed must be an integer or null" }
        return value.asLong.also { require(it >= 0L) { "imageSeed must be non-negative" } }
    }
    var presets = before.presets
    val additions = args.get("presetAdds")
    if (additions != null) {
        require(additions.isJsonArray && additions.asJsonArray.size() <= 20) { "presetAdds exceeds limit" }
        val ids = presets.mapTo(mutableSetOf(), SceneMediaPresetEntry::id)
        for (element in additions.asJsonArray) {
            require(element.isJsonObject) { "preset addition must be an object" }
            val entry = element.asJsonObject
            require(entry.keySet().all { it in setOf("id", "category", "name", "text", "enabled", "target", "request") }) { "unknown preset addition property" }
            val id = entry.scenePromptText("id")?.trim()?.takeIf(String::isNotBlank)?.take(80) ?: UUID.randomUUID().toString()
            require(ids.add(id)) { "duplicate preset id" }
            val category = runCatching { SceneMediaPresetCategory.valueOf(requiredString(entry, "category")) }
                .getOrElse { throw IllegalArgumentException("invalid preset category") }
            val name = requiredString(entry, "name").trim().take(100)
            val text = requiredString(entry, "text").trim().take(1000)
            val enabledValue = entry.get("enabled")
            require(enabledValue.isJsonPrimitive && enabledValue.asJsonPrimitive.isBoolean) { "enabled must be boolean" }
            val target = runCatching { SceneMediaPromptTarget.valueOf(entry.get("target")?.asString ?: SceneMediaPromptTarget.ALL.name) }
                .getOrElse { throw IllegalArgumentException("invalid prompt target") }
            val request = runCatching {
                io.legado.app.domain.model.SceneMediaPresetRequest.valueOf(
                    entry.get("request")?.asString ?: io.legado.app.domain.model.SceneMediaPresetRequest.FINAL_IMAGE_PROMPT.name,
                )
            }.getOrElse { throw IllegalArgumentException("invalid preset request") }
            presets = presets + SceneMediaPresetEntry(id, category, name, text, enabledValue.asBoolean, target, request)
        }
    }
    val updates = args.get("presetUpdates")
    if (updates != null) {
        require(updates.isJsonArray) { "presetUpdates must be an array" }
        val ids = mutableSetOf<String>()
        val entries = updates.asJsonArray.map { element ->
            require(element.isJsonObject) { "preset update must be an object" }
            val patch = element.asJsonObject
            require(patch.keySet().all { it in setOf("id", "name", "text", "enabled", "target", "request", "category") }) { "unknown preset property" }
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
            val category = if (!patch.has("category")) current.category else {
                runCatching { SceneMediaPresetCategory.valueOf(strictString(patch.get("category"), "category")) }
                    .getOrElse { throw IllegalArgumentException("invalid preset category") }
            }
            val request = if (!patch.has("request")) current.request else {
                runCatching { io.legado.app.domain.model.SceneMediaPresetRequest.valueOf(strictString(patch.get("request"), "request")) }
                    .getOrElse { throw IllegalArgumentException("invalid preset request") }
            }
            current.copy(name = patchText("name", current.name), text = patchText("text", current.text),
                enabled = patchBool("enabled", current.enabled), target = target, category = category, request = request)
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
    if (args.has("presetText")) {
        val requestedId = args.scenePromptText("presetId")?.trim()?.takeIf(String::isNotBlank)
        val requestedName = args.scenePromptText("presetName")?.trim()?.takeIf(String::isNotBlank)
        val exactIdMatches = requestedId?.let { id -> presets.filter { it.id == id } }.orEmpty()
        val exactNameMatches = requestedName?.let { name -> presets.filter { it.name.equals(name, ignoreCase = true) } }.orEmpty()
        val matches = when {
            exactIdMatches.size == 1 -> exactIdMatches
            exactIdMatches.size > 1 -> exactIdMatches
            exactNameMatches.isNotEmpty() -> exactNameMatches
            requestedId != null && presets.size == 1 -> presets
            requestedId == null && requestedName == null && presets.size == 1 -> presets
            else -> throw IllegalArgumentException("Preset is unknown or ambiguous; read current preset ids/names and update with presetUpdates")
        }
        require(matches.size == 1) { "preset selector is unknown or ambiguous; use an exact id from the latest settings snapshot" }
        val id = matches.single().id
        val text = args.scenePromptText("presetText") ?: ""
        presets = presets.map { if (it.id == id) it.copy(text = text) else it }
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
    val imageSize = if (args.has("imageSize")) {
        val raw = text("imageSize", before.imageSize).trim()
        require(raw.isEmpty() || normalizeImageSize(raw) != null) { "imageSize has an unsupported value" }
        normalizeImageSize(raw).orEmpty()
    } else before.imageSize
    val aspectRatio = if (args.has("imageAspectRatio")) {
        val raw = text("imageAspectRatio", before.imageAspectRatio).trim()
        require(raw in setOf("", "1:1", "3:4", "4:3", "9:16", "16:9")) { "imageAspectRatio has an unsupported value" }
        raw
    } else before.imageAspectRatio
    return before.copy(
        enabled = if (args.has("enabled")) nullableBoolean("enabled", before.enabled) ?: false else before.enabled,
        lookahead = intValue("lookahead", before.lookahead, 1..20),
        imageConcurrency = intValue("imageConcurrency", before.imageConcurrency, 1..10),
        poseRecipeId = text("poseRecipeId", before.poseRecipeId),
        costumeRecipeId = text("costumeRecipeId", before.costumeRecipeId),
        portraitRecipeId = text("portraitRecipeId", before.portraitRecipeId),
        characterRecipeId = text("characterRecipeId", before.characterRecipeId),
        modelId = text("modelId", before.modelId).trim(),
        textModelId = text("textModelId", before.textModelId).trim(),
        kind = SceneMediaKind.entries.first { it.name == enumValue("kind", before.kind.name, SceneMediaKind.entries.map { value -> value.name }) },
        preset = SceneMediaPreset.entries.first { it.name == enumValue("preset", before.preset.name, SceneMediaPreset.entries.map { value -> value.name }) },
        placement = SceneMediaPlacement.entries.first { it.name == enumValue("placement", before.placement.name, SceneMediaPlacement.entries.map { value -> value.name }) },
        sceneLimit = intValue("sceneLimit", before.sceneLimit, 1..3),
        promptFormat = enumValue("promptFormat", before.promptFormat.name, SceneMediaPromptFormat.entries.map { it.name }).let(SceneMediaPromptFormat::valueOf),
        imageTimeoutSeconds = intValue("imageTimeoutSeconds", before.imageTimeoutSeconds, 60..1800),
        imageAspectRatio = aspectRatio,
        imageSize = imageSize,
        imageSeed = seedValue(),
        positivePrompt = text("positivePrompt", before.positivePrompt),
        negativePrompt = text("negativePrompt", before.negativePrompt),
        contentGuard = text("contentGuard", before.contentGuard),
        characterPrompt = text("characterPrompt", before.characterPrompt),
        sceneSelectionPrompt = text("sceneSelectionPrompt", before.sceneSelectionPrompt),
        worldStyleGenerationPrompt = text("worldStyleGenerationPrompt", before.worldStyleGenerationPrompt),
        compositionPrompt = text("compositionPrompt", before.compositionPrompt),
        deepVisualEnabled = if (args.has("deepVisualEnabled")) nullableBoolean("deepVisualEnabled", before.deepVisualEnabled) ?: false else before.deepVisualEnabled,
        deepVisualModelId = text("deepVisualModelId", before.deepVisualModelId).trim(),
        deepVisualIntervalChapters = intValue("deepVisualIntervalChapters", before.deepVisualIntervalChapters, 1..100),
        deepVisualWindowChapters = intValue("deepVisualWindowChapters", before.deepVisualWindowChapters, 1..20),
        deepVisualPrompt = text("deepVisualPrompt", before.deepVisualPrompt),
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
        require(patch.keySet().all { it in setOf("id", "profileId", "profileName", "characterName", "name", "manualAppearance", "manualRace", "manualGender", "manualAnimeReference", "manualPrompt", "manualState", "customAttributePatches") }) { "profile field is read-only or unknown" }
        val requestedId = (patch.scenePromptText("id") ?: patch.scenePromptText("profileId"))?.trim()?.takeIf(String::isNotBlank)
        val requestedName = (patch.scenePromptText("profileName") ?: patch.scenePromptText("characterName") ?: patch.scenePromptText("name"))
            ?.trim()?.takeIf(String::isNotBlank)
        require(requestedId != null || requestedName != null) { "profile selector required: provide id or profileName from the latest settings snapshot" }
        val exactIdMatches = requestedId?.let { id -> currentProfiles.withIndex().filter { it.value.id == id } }.orEmpty()
        val exactNameMatches = requestedName?.let { name -> currentProfiles.withIndex().filter { (_, profile) ->
            profile.name.equals(name, ignoreCase = true) || profile.aliases.any { it.equals(name, ignoreCase = true) }
        } }.orEmpty()
        val matches = when {
            exactIdMatches.size == 1 -> exactIdMatches
            exactIdMatches.size > 1 -> exactIdMatches
            exactNameMatches.isNotEmpty() -> exactNameMatches
            else -> emptyList()
        }
        require(matches.size == 1) { "profile selector is unknown or ambiguous; use an exact id from the latest settings snapshot" }
        val originalIndex = matches.single().index
        val id = currentProfiles[originalIndex].id
        require(ids.add(id)) { "duplicate profile patch" }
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
                val keys = setOf("clothing", "expression", "weather", "lighting", "itemState", "action", "location")
                require(statePatch.keySet().all { it in keys }) { "manualState contains read-only field" }
                val previous = state ?: SceneVisualState(profile.firstChapter, profile.firstOffset, profile.evidence)
                fun part(key: String, old: String): String {
                    if (!statePatch.has(key)) return old
                    val value = strictString(statePatch.get(key), key).trim()
                    require(value.length <= 320) { "$key exceeds 320 characters" }
                    return value
                }
                previous.copy(clothing = part("clothing", previous.clothing), expression = part("expression", previous.expression),
                    weather = part("weather", previous.weather), lighting = part("lighting", previous.lighting), itemState = part("itemState", previous.itemState),
                    action = part("action", previous.action), location = part("location", previous.location))
                    .takeIf { listOf(it.clothing, it.expression, it.weather, it.lighting, it.itemState, it.action, it.location).any(String::isNotEmpty) }
            }
        }
        var customAttributes = profile.manualCustomAttributes
        var customAttributeNames = profile.customAttributeNames
        if (patch.has("customAttributePatches")) {
            val customPatch = patch.get("customAttributePatches")
            require(customPatch.isJsonArray && customPatch.asJsonArray.size() <= 40) { "customAttributePatches exceeds limit" }
            val names = mutableSetOf<String>()
            for (customElement in customPatch.asJsonArray) {
                require(customElement.isJsonObject) { "custom attribute patch must be object" }
                val custom = customElement.asJsonObject
                require(custom.keySet() == setOf("name", "value")) { "custom attribute patch requires name and value" }
                val name = strictString(custom.get("name"), "name").trim().take(48)
                require(name.isNotBlank() && names.add(name.lowercase())) { "custom attribute name is empty or duplicated" }
                val valueElement = custom.get("value")
                val value = if (valueElement is JsonNull) "" else strictString(valueElement, "value").trim().take(240)
                customAttributes = customAttributes + (name to value)
                customAttributeNames = (customAttributeNames + name).distinct()
            }
            require((profile.customAttributes.keys + customAttributes.keys + customAttributeNames).distinct().size <= 40) { "too many custom attributes" }
        }
        result[index] = profile.copy(
            customAttributeNames = customAttributeNames,
            manualCustomAttributes = customAttributes,
            manualAppearance = manualText("manualAppearance", profile.manualAppearance),
            manualRace = manualText("manualRace", profile.manualRace)?.take(80),
            manualGender = manualText("manualGender", profile.manualGender)?.lowercase()?.takeIf { it in setOf("male", "female", "unknown") },
            manualAnimeReference = manualText("manualAnimeReference", profile.manualAnimeReference)?.take(160),
            manualPrompt = manualText("manualPrompt", profile.manualPrompt),
            manualState = state,
        )
    }
    val addedGlobalKeys = result.flatMap { it.customAttributeNames }.distinct()
    if (addedGlobalKeys.isNotEmpty()) {
        for (index in result.indices) {
            result[index] = result[index].copy(customAttributeNames = (result[index].customAttributeNames + addedGlobalKeys).distinct())
        }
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
