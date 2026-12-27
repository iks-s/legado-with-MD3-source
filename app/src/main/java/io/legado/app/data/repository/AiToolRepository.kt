package io.legado.app.data.repository

import com.google.gson.JsonObject
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonPrimitive
import io.legado.app.data.dao.AiArtifactDao
import io.legado.app.data.dao.BookChapterDao
import io.legado.app.data.dao.BookDao
import io.legado.app.data.dao.BookmarkDao
import io.legado.app.data.dao.ReadRecordDao
import io.legado.app.data.entities.AiArtifact
import io.legado.app.data.entities.AiMemory
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookCharacterEvent
import io.legado.app.data.entities.BookCharacterProfile
import io.legado.app.data.entities.BookCharacterRelation
import io.legado.app.data.entities.BookKnowledgeEntry
import io.legado.app.data.entities.BookOutlineNode
import io.legado.app.domain.gateway.AiMemoryGateway
import io.legado.app.domain.gateway.AiToolGateway
import io.legado.app.domain.gateway.BookKnowledgeGateway
import io.legado.app.domain.gateway.PrivateAccessGateway
import io.legado.app.domain.gateway.SceneMediaSettingsGateway
import io.legado.app.domain.model.SceneMediaBookSettings
import io.legado.app.domain.model.SceneMediaPresetEntry
import io.legado.app.domain.model.SceneMediaSettings
import io.legado.app.domain.model.SceneVisualProfile
import io.legado.app.domain.model.SceneVisualState
import io.legado.app.domain.model.SCENE_VISUAL_LIMIT
import io.legado.app.domain.model.AiToolCall
import io.legado.app.domain.model.AiToolDefinition
import io.legado.app.domain.model.AiToolResult
import io.legado.app.domain.model.SceneMediaPresetCategory
import io.legado.app.domain.model.SceneMediaPromptTarget
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.ContentProcessor
import io.legado.app.utils.GSON
import io.legado.app.utils.MD5Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.uuid.Uuid
import splitties.init.appCtx
import android.content.Context
import kotlinx.serialization.json.Json

class AiToolRepository(
    private val bookDao: BookDao,
    private val bookChapterDao: BookChapterDao,
    private val bookmarkDao: BookmarkDao,
    private val readRecordDao: ReadRecordDao,
    private val aiArtifactDao: AiArtifactDao,
    private val aiMemoryGateway: AiMemoryGateway,
    private val bookKnowledgeGateway: BookKnowledgeGateway,
    private val privateAccessGateway: PrivateAccessGateway,
    private val sceneMediaSettingsGateway: SceneMediaSettingsGateway,
    private val sceneMediaRepository: SceneMediaRepository,
) : AiToolGateway {

    /**
     * 私密书在未获准时一律当作**不存在**：书名、简介、目录、正文都不交给模型。
     *
     * 判定复用与书架/详情页同一套规则（单本标记 ∪ 所属私密分组 + 授权），工具全是同步拼接，
     * 所以走同步读——调用方已经在 Dispatchers.IO 上（见 [execute]）。
     * 返回的错误刻意与"书不存在"完全一致，不泄露"这本书是私密的"。
     */
    private fun isReadable(bookUrl: String): Boolean {
        val facts = bookDao.privateFacts(bookUrl)
        return !facts.isPrivate ||
                privateAccessGateway.isGrantedNow(bookUrl, facts.groupMask)
    }

    private fun Book.isReadable(): Boolean = isReadable(bookUrl)

    /** 只有书名+作者时（书签、阅读统计）按名作者反查一次再判定；查不到就当与私密无关 */
    private fun isReadable(name: String, author: String): Boolean {
        if (name.isBlank() || author.isBlank()) return true
        val book = bookDao.getBook(name, author) ?: return true
        return book.isReadable()
    }

    override fun availableTools(): List<AiToolDefinition> = tools

    override fun requiresConfirmation(toolName: String): Boolean {
        return toolName in confirmationRequiredTools
    }

    override suspend fun execute(call: AiToolCall): AiToolResult = withContext(Dispatchers.IO) {
        val args = call.arguments.toJsonObject()
        val content = when (call.name) {
            TOOL_ENABLE_AI_DEBUG -> debugToggle(args, true)
            TOOL_DISABLE_AI_DEBUG -> debugToggle(args, false)
            TOOL_READ_AI_DEBUG -> readAiDebugSnapshot(args)
            TOOL_UPDATE_AI_DEBUG -> updateAiDebugSettings(args)
            TOOL_ROLLBACK_AI_DEBUG -> rollbackAiDebugSettings()
            TOOL_SEARCH_BOOKS -> searchBooks(args)
            TOOL_GET_BOOK_DETAIL -> getBookDetail(args)
            TOOL_LIST_BOOK_CHAPTERS -> listBookChapters(args)
            TOOL_GET_CHAPTER_CONTENT -> getChapterContent(args)
            TOOL_GET_CHAPTER_WINDOW -> getChapterWindow(args)
            TOOL_SEARCH_CHAPTER_CONTENT -> searchChapterContent(args)
            TOOL_SEARCH_BOOKMARKS -> searchBookmarks(args)
            TOOL_GET_READING_STATS -> getReadingStats(args)
            TOOL_GET_AI_ARTIFACTS -> getAiArtifacts(args)
            TOOL_SEARCH_BOOK_CHARACTERS -> searchBookCharacters(args)
            TOOL_GET_CHARACTER_PROFILE -> getCharacterProfile(args)
            TOOL_SEARCH_BOOK_KNOWLEDGE -> searchBookKnowledge(args)
            TOOL_GET_BOOK_OUTLINE -> getBookOutline(args)
            TOOL_SAVE_AI_ARTIFACT -> saveAiArtifact(args)
            TOOL_SAVE_BOOK_CHARACTER_PROFILE -> saveBookCharacterProfile(args)
            TOOL_SAVE_BOOK_CHARACTER_EVENT -> saveBookCharacterEvent(args)
            TOOL_SAVE_BOOK_CHARACTER_RELATION -> saveBookCharacterRelation(args)
            TOOL_SAVE_BOOK_KNOWLEDGE_ENTRY -> saveBookKnowledgeEntry(args)
            TOOL_SAVE_BOOK_OUTLINE_NODE -> saveBookOutlineNode(args)
            TOOL_SAVE_MEMORY -> saveMemory(args)
            TOOL_RECALL_MEMORY -> recallMemory(args)
            TOOL_DELETE_MEMORY -> deleteMemory(args)
            TOOL_UPDATE_SCENE_PROMPT_SETTINGS -> updateScenePromptSettings(args)
            TOOL_READ_SCENE_PROMPT_SETTINGS -> readScenePromptSettings(args)
            else -> """{"error":"Unknown tool: ${call.name}"}"""
        }
        AiToolResult(
            callId = call.id,
            name = call.name,
            content = content
        )
    }

    private suspend fun readScenePromptSettings(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val settings = sceneMediaSettingsGateway.settings.value
        val section = args.get("section")?.takeIf { it.isJsonPrimitive }?.asString
        val presetId = args.get("presetId")?.takeIf { it.isJsonPrimitive }?.asString
        val profileId = args.get("profileId")?.takeIf { it.isJsonPrimitive }?.asString
        val snapshot = scenePromptSettingsSnapshot(settings, book.bookUrl, sceneMediaRepository.visualProfiles(book.bookUrl)).toMutableMap()
        if (presetId != null) {
            val preset = settings.presets.firstOrNull { it.id == presetId }
                ?: return GSON.toJson(mapOf("error" to "preset not found", "presetId" to presetId))
            return GSON.toJson(mapOf("preset" to mapOf("id" to preset.id, "name" to preset.name, "category" to preset.category.name, "request" to preset.request.name, "enabled" to preset.enabled, "target" to preset.target.name, "text" to preset.text)))
        }
        if (profileId != null) {
            val profile = sceneMediaRepository.visualProfiles(book.bookUrl).firstOrNull { it.id == profileId }
                ?: return GSON.toJson(mapOf("error" to "profile not found", "profileId" to profileId))
            return GSON.toJson(mapOf("profile" to profile))
        }
        if (section != null) {
            val selected = when (section) {
                "global" -> snapshot["global"]
                "bookOverrides" -> snapshot["bookOverrides"]
                "presetCatalog" -> snapshot["presetCatalog"]
                "presetRequestMap" -> snapshot["presetRequestMap"]
                "profileCatalog" -> snapshot["profileCatalog"]
                else -> return GSON.toJson(mapOf("error" to "unknown section", "sections" to listOf("global", "bookOverrides", "presetCatalog", "presetRequestMap", "profileCatalog")))
            }
            return GSON.toJson(mapOf("section" to section, "data" to selected))
        }
        return GSON.toJson(snapshot)
    }

    private val debugPreferences by lazy { appCtx.getSharedPreferences("ai_debug_interface", Context.MODE_PRIVATE) }
    private fun debugEnabled(): Boolean = debugPreferences.getBoolean("enabled", false)

    private fun debugToggle(args: JsonObject, enabled: Boolean): String {
        debugPreferences.edit()
            .putBoolean("enabled", enabled)
            .putLong("changedAt", System.currentTimeMillis())
            .putString("lastAction", if (enabled) "enable" else "disable")
            .apply()
        return GSON.toJson(mapOf("enabled" to enabled, "changedAt" to System.currentTimeMillis()))
    }

    private suspend fun readAiDebugSnapshot(args: JsonObject): String {
        if (!debugEnabled()) return GSON.toJson(mapOf("enabled" to false, "error" to "AI 调试接口未开启"))
        val book = resolveBook(args) ?: return GSON.toJson(mapOf("error" to "Book not found"))
        val settings = sceneMediaSettingsGateway.settings.value.effectiveForBook(book.bookUrl)
        val tasks = sceneMediaRepository.taskRecords(book.bookUrl).take(8).map { task ->
            mapOf("key" to task.key, "chapterIndex" to task.chapterIndex, "chapterTitle" to task.chapterTitle,
                "status" to if (task.complete) "complete" else if (task.inFlight) "running" else if (task.error != null) "failed" else "pending",
                "stage" to task.stage, "error" to task.error, "imageRequest" to task.imageRequest.take(3000),
                "imageResponse" to task.imageResponse.take(3000), "prompt" to task.prompts.firstOrNull()?.take(6000))
        }
        val profiles = sceneMediaRepository.visualProfiles(book.bookUrl).take(100).map {
            mapOf("id" to it.id, "name" to it.name, "aliases" to it.aliases,
                "identity" to it.promptAt(it.firstChapter).take(2000), "currentState" to it.dynamicStates.lastOrNull()?.promptText().orEmpty().take(1000))
        }
        return GSON.toJson(mapOf(
            "enabled" to true,
            "book" to mapOf("url" to book.bookUrl, "name" to book.name, "author" to book.author),
            "settings" to mapOf("modelId" to settings.modelId, "textModelId" to settings.textModelId,
                "imageConcurrency" to settings.imageConcurrency, "style" to settings.style,
                "positivePrompt" to settings.positivePrompt, "negativePrompt" to settings.negativePrompt,
                "characterPrompt" to settings.characterPrompt, "sceneSelectionPrompt" to settings.sceneSelectionPrompt,
                "compositionPrompt" to settings.compositionPrompt, "presets" to settings.presets.map { it.name }),
            "profiles" to profiles,
            "recentTasks" to tasks,
            "diagnosticHints" to tasks.mapNotNull { task ->
                when {
                    task["error"] != null -> "第${task["chapterIndex"]}章存在失败：${task["error"]}"
                    task["prompt"].toString().length < 200 -> "第${task["chapterIndex"]}章最终提示词过短，建议检查提示词模型输出"
                    else -> null
                }
            },
        ))
    }

    private suspend fun updateAiDebugSettings(args: JsonObject): String {
        if (!debugEnabled()) return GSON.toJson(mapOf("updated" to false, "error" to "AI 调试接口未开启"))
        val before = sceneMediaSettingsGateway.settings.value
        debugPreferences.edit().putString("rollbackSettings", Json.encodeToString(SceneMediaSettings.serializer(), before)).apply()
        val result = updateScenePromptSettings(args).toJsonObject()
        debugPreferences.edit().putLong("lastUpdateAt", System.currentTimeMillis()).putString("lastUpdate", result.toString().take(4000)).apply()
        return GSON.toJson(mapOf("updated" to true, "result" to result, "rollbackAvailable" to true))
    }

    private fun rollbackAiDebugSettings(): String {
        if (!debugEnabled()) return GSON.toJson(mapOf("updated" to false, "error" to "AI 调试接口未开启"))
        val raw = debugPreferences.getString("rollbackSettings", null) ?: return GSON.toJson(mapOf("updated" to false, "error" to "没有可回滚的调试修改"))
        val old = runCatching { Json.decodeFromString<SceneMediaSettings>(raw) }.getOrNull()
            ?: return GSON.toJson(mapOf("updated" to false, "error" to "回滚设置损坏"))
        sceneMediaSettingsGateway.update { old }
        debugPreferences.edit().remove("rollbackSettings").putLong("lastRollbackAt", System.currentTimeMillis()).apply()
        return GSON.toJson(mapOf("updated" to true, "rolledBack" to true))
    }

    private suspend fun updateScenePromptSettings(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        // Validate the complete patch before writing either independent store.
        val before = sceneMediaSettingsGateway.settings.value
        val validation = applyScenePromptSettingsPatch(before, book.bookUrl, args)
        if (args.has("modelId") || args.has("textModelId") || args.has("kind")) {
            sceneMediaRepository.validateAiToolModelSettings(validation)
        }
        val currentProfiles = if (args.has("visualProfilePatches")) {
            sceneMediaRepository.visualProfiles(book.bookUrl)
        } else null
        currentProfiles?.let { applyVisualProfilePatches(it, args) }

        // Preferences and profile files are independent stores; no cross-store atomicity is promised.
        var settingsSaved = false
        if (validation != before) {
            sceneMediaSettingsGateway.update { current ->
                val next = applyScenePromptSettingsPatch(current, book.bookUrl, args, currentBookUrl = book.bookUrl)
                settingsSaved = next != current
                next
            }
        }
        var profilesSaved = false
        if (currentProfiles != null && args.has("visualProfilePatches")) {
            try {
                sceneMediaRepository.updateVisualProfiles(book.bookUrl) { latest ->
                    applyVisualProfilePatches(currentProfiles, args, currentProfiles = latest)
                }
                profilesSaved = true
            } catch (error: Exception) {
                return GSON.toJson(mapOf(
                    "updated" to false,
                    "settingsSaved" to settingsSaved,
                    "profilesSaved" to false,
                    "crossStoreAtomicity" to false,
                    "error" to (error.message ?: "Profile update failed"),
                ))
            }
        }
        return GSON.toJson(mapOf(
            "updated" to true,
            "settingsSaved" to settingsSaved,
            "profilesSaved" to profilesSaved,
            "crossStoreAtomicity" to false,
        ))
    }

    private fun searchBooks(args: JsonObject): String {
        val query = args.string("query").orEmpty().trim()
        val limit = args.int("limit", 8).coerceIn(1, 20)
        val books = bookDao.all
            .asSequence()
            .filter { it.isReadable() }
            .filter { book ->
                query.isBlank() ||
                    book.name.contains(query, ignoreCase = true) ||
                    book.author.contains(query, ignoreCase = true) ||
                    book.originName.contains(query, ignoreCase = true)
            }
            .sortedByDescending { it.durChapterTime }
            .take(limit)
            .map { it.toSummaryMap() }
            .toList()
        return GSON.toJson(mapOf("books" to books))
    }

    private fun getBookDetail(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        return GSON.toJson(
            book.toSummaryMap() + mapOf(
                "bookUrl" to book.bookUrl,
                "kind" to book.kind,
                "intro" to book.getDisplayIntro(),
                "remark" to book.remark,
                "latestChapterTitle" to book.latestChapterTitle,
                "lastCheckCount" to book.lastCheckCount,
                "canUpdate" to book.canUpdate
            )
        )
    }

    private fun listBookChapters(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val query = args.string("query").orEmpty().trim()
        val start = args.int("start", 0).coerceAtLeast(0)
        val limit = args.int("limit", 20).coerceIn(1, 80)
        val chapters = if (query.isBlank()) {
            bookChapterDao.getChapterList(book.bookUrl, start, start + limit - 1)
        } else {
            bookChapterDao.search(book.bookUrl, query).drop(start).take(limit)
        }
        return GSON.toJson(
            mapOf(
                "book" to book.toIdentityMap(),
                "chapters" to chapters.map {
                    mapOf(
                        "index" to it.index,
                        "title" to it.title,
                        "isVolume" to it.isVolume,
                        "wordCount" to it.wordCount,
                        "tag" to it.tag
                    )
                }
            )
        )
    }

    private fun getChapterContent(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val chapterIndex = args.int("chapterIndex", book.durChapterIndex).coerceAtLeast(0)
        val maxChars = args.int("maxChars", 6000).coerceIn(500, 12000)
        val chapter = bookChapterDao.getChapter(book.bookUrl, chapterIndex)
            ?: return """{"error":"Chapter not found"}"""
        val rawContent = BookHelp.getContent(book, chapter)
            ?: return """{"error":"Chapter content is not cached locally"}"""
        val content = ContentProcessor.get(book.name, book.origin)
            .getContent(book, chapter, rawContent, includeTitle = false)
            .toString()
            .take(maxChars)
        return GSON.toJson(
            mapOf(
                "book" to book.toIdentityMap(),
                "chapter" to mapOf("index" to chapter.index, "title" to chapter.title),
                "truncated" to (content.length < rawContent.length),
                "content" to content
            )
        )
    }

    private fun getChapterWindow(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val centerChapterIndex = args.int("chapterIndex", book.durChapterIndex).coerceAtLeast(0)
        val before = args.int("before", 1).coerceIn(0, 5)
        val after = args.int("after", 1).coerceIn(0, 5)
        val maxCharsPerChapter = args.int("maxCharsPerChapter", 2500).coerceIn(300, 6000)
        val start = (centerChapterIndex - before).coerceAtLeast(0)
        val end = centerChapterIndex + after
        val chapters = bookChapterDao.getChapterList(book.bookUrl, start, end)
            .map { chapter ->
                val rawContent = BookHelp.getContent(book, chapter)
                val processedContent = rawContent?.let {
                    ContentProcessor.get(book.name, book.origin)
                        .getContent(book, chapter, it, includeTitle = false)
                        .toString()
                }
                mapOf(
                    "index" to chapter.index,
                    "title" to chapter.title,
                    "isCenter" to (chapter.index == centerChapterIndex),
                    "isCached" to (processedContent != null),
                    "truncated" to ((processedContent?.length ?: 0) > maxCharsPerChapter),
                    "content" to processedContent.orEmpty().take(maxCharsPerChapter)
                )
            }
        return GSON.toJson(
            mapOf(
                "book" to book.toIdentityMap(),
                "centerChapterIndex" to centerChapterIndex,
                "chapters" to chapters
            )
        )
    }

    private fun searchChapterContent(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val query = args.string("query").orEmpty().trim()
        if (query.isBlank()) return """{"error":"query is required"}"""
        val aroundChapterIndex = args.int("aroundChapterIndex", book.durChapterIndex)
        val limit = args.int("limit", 6).coerceIn(1, 20)
        val maxChars = args.int("maxChars", 800).coerceIn(200, 2000)
        val chapters = bookChapterDao.getChapterList(book.bookUrl)
            .sortedWith(
                compareBy<io.legado.app.data.entities.BookChapter> {
                    kotlin.math.abs(it.index - aroundChapterIndex)
                }.thenBy { it.index }
            )
        val matches = mutableListOf<Map<String, Any?>>()
        for (chapter in chapters) {
            if (matches.size >= limit) break
            val rawContent = BookHelp.getContent(book, chapter) ?: continue
            val content = ContentProcessor.get(book.name, book.origin)
                .getContent(book, chapter, rawContent, includeTitle = false)
                .toString()
            val titleMatch = chapter.title.contains(query, ignoreCase = true)
            val contentIndex = content.indexOf(query, ignoreCase = true)
            if (!titleMatch && contentIndex < 0) continue
            val excerpt = if (contentIndex >= 0) {
                content.excerptAround(contentIndex, maxChars)
            } else {
                content.take(maxChars)
            }
            matches += mapOf(
                "index" to chapter.index,
                "title" to chapter.title,
                "matchedTitle" to titleMatch,
                "excerpt" to excerpt,
                "truncated" to (excerpt.length < content.length)
            )
        }
        return GSON.toJson(
            mapOf(
                "book" to book.toIdentityMap(),
                "query" to query,
                "aroundChapterIndex" to aroundChapterIndex,
                "matches" to matches
            )
        )
    }

    private fun searchBookmarks(args: JsonObject): String {
        val query = args.string("query").orEmpty().trim()
        val limit = args.int("limit", 10).coerceIn(1, 30)
        val bookName = args.string("bookName")?.trim().orEmpty()
        val bookAuthor = args.string("bookAuthor")?.trim().orEmpty()
        val bookmarks = bookmarkDao.all
            .asSequence()
            // 私密书未获准时连笔记与正文片段都不给
            .filter { isReadable(it.bookName, it.bookAuthor) }
            .filter { bookmark ->
                (bookName.isBlank() || bookmark.bookName.equals(bookName, ignoreCase = true)) &&
                    (bookAuthor.isBlank() || bookmark.bookAuthor.equals(bookAuthor, ignoreCase = true)) &&
                    (query.isBlank() ||
                        bookmark.bookName.contains(query, ignoreCase = true) ||
                        bookmark.bookAuthor.contains(query, ignoreCase = true) ||
                        bookmark.chapterName.contains(query, ignoreCase = true) ||
                        bookmark.content.contains(query, ignoreCase = true) ||
                        bookmark.bookText.contains(query, ignoreCase = true))
            }
            .sortedWith(compareBy({ it.bookName }, { it.chapterIndex }, { it.chapterPos }))
            .take(limit)
            .map {
                mapOf(
                    "bookName" to it.bookName,
                    "bookAuthor" to it.bookAuthor,
                    "chapterIndex" to it.chapterIndex,
                    "chapterName" to it.chapterName,
                    "chapterPos" to it.chapterPos,
                    "note" to it.content,
                    "text" to it.bookText.take(500),
                    "time" to it.time
                )
            }
            .toList()
        return GSON.toJson(mapOf("bookmarks" to bookmarks))
    }

    private fun getReadingStats(args: JsonObject): String {
        val query = args.string("query").orEmpty().trim()
        val date = args.string("date")?.trim().orEmpty()
        val limit = args.int("limit", 10).coerceIn(1, 30)
        val records = readRecordDao.all
            .asSequence()
            .filter { isReadable(it.bookName, it.bookAuthor) }
            .filter {
                query.isBlank() ||
                    it.bookName.contains(query, ignoreCase = true) ||
                    it.bookAuthor.contains(query, ignoreCase = true)
            }
            .sortedByDescending { it.lastRead }
            .take(limit)
            .map {
                mapOf(
                    "bookName" to it.bookName,
                    "bookAuthor" to it.bookAuthor,
                    "readTimeMillis" to it.readTime,
                    "lastReadTime" to it.lastRead
                )
            }
            .toList()
        val dailyDetails = readRecordDao.allDetail
            .asSequence()
            .filter {
                (date.isBlank() || it.date == date) &&
                    (query.isBlank() ||
                        it.bookName.contains(query, ignoreCase = true) ||
                        it.bookAuthor.contains(query, ignoreCase = true))
            }
            .sortedWith(compareByDescending<io.legado.app.data.entities.readRecord.ReadRecordDetail> { it.date }
                .thenByDescending { it.lastReadTime })
            .take(limit)
            .map {
                mapOf(
                    "date" to it.date,
                    "bookName" to it.bookName,
                    "bookAuthor" to it.bookAuthor,
                    "readTimeMillis" to it.readTime,
                    "readWords" to it.readWords,
                    "firstReadTime" to it.firstReadTime,
                    "lastReadTime" to it.lastReadTime
                )
            }
            .toList()
        return GSON.toJson(
            mapOf(
                "totalReadTimeMillis" to readRecordDao.all.sumOf { it.readTime },
                "recentRecords" to records,
                "dailyDetails" to dailyDetails
            )
        )
    }

    private suspend fun getAiArtifacts(args: JsonObject): String {
        val book = resolveBook(args)
        val taskType = args.string("taskType")?.trim()?.takeIf { it.isNotBlank() }
        val chapterIndex = args.string("chapterIndex")?.toIntOrNull()
        val limit = args.int("limit", 8).coerceIn(1, 30)
        val artifacts = aiArtifactDao.queryArtifacts(
            bookUrl = book?.bookUrl,
            taskType = taskType,
            chapterIndex = chapterIndex,
            limit = limit
        ).map {
            mapOf(
                "id" to it.id,
                "bookUrl" to it.bookUrl,
                "chapterIndex" to it.chapterIndex,
                "taskType" to it.taskType,
                "status" to it.status,
                "modelProfileId" to it.modelProfileId,
                "updatedAt" to it.updatedAt,
                "output" to it.output.orEmpty().take(4000),
                "errorMessage" to it.errorMessage,
                "truncated" to (it.output.orEmpty().length > 4000)
            )
        }
        return GSON.toJson(
            mapOf(
                "book" to book?.toIdentityMap(),
                "artifacts" to artifacts
            )
        )
    }

    private suspend fun searchBookCharacters(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val query = args.string("query").orEmpty().trim()
        val limit = args.int("limit", 8).coerceIn(1, 30)
        val profiles = bookKnowledgeGateway.searchCharacterProfiles(
            bookUrl = book.bookUrl,
            query = query,
            limit = limit,
        ).map { it.toToolMap() }
        return GSON.toJson(
            mapOf(
                "book" to book.toIdentityMap(),
                "query" to query,
                "characters" to profiles,
            )
        )
    }

    private suspend fun getCharacterProfile(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val idOrName = args.string("characterId")
            ?: args.string("characterName")
            ?: return """{"error":"characterId or characterName is required"}"""
        val profile = bookKnowledgeGateway.getCharacterProfile(book.bookUrl, idOrName.trim())
            ?: return """{"error":"Character not found"}"""
        val maxChapterIndex = args.string("maxChapterIndex")?.toIntOrNull()
            ?: args.string("chapterIndex")?.toIntOrNull()
        val limit = args.int("limit", 20).coerceIn(1, 60)
        val events = bookKnowledgeGateway.getCharacterEvents(
            bookUrl = book.bookUrl,
            characterId = profile.id,
            maxChapterIndex = maxChapterIndex,
            limit = limit,
        ).map { it.toToolMap() }
        val relations = bookKnowledgeGateway.getCharacterRelations(
            bookUrl = book.bookUrl,
            characterId = profile.id,
            limit = limit,
        ).map { it.toToolMap() }
        return GSON.toJson(
            mapOf(
                "book" to book.toIdentityMap(),
                "character" to profile.toToolMap(),
                "maxChapterIndex" to maxChapterIndex,
                "events" to events,
                "relations" to relations,
            )
        )
    }

    private suspend fun searchBookKnowledge(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val query = args.string("query").orEmpty().trim()
        val type = args.string("type")?.trim()?.takeIf { it.isNotBlank() }
        val chapterIndex = args.string("chapterIndex")?.toIntOrNull()
        val limit = args.int("limit", 12).coerceIn(1, 50)
        val entries = bookKnowledgeGateway.searchKnowledgeEntries(
            bookUrl = book.bookUrl,
            query = query,
            type = type,
            chapterIndex = chapterIndex,
            limit = limit,
        ).map { it.toToolMap() }
        return GSON.toJson(
            mapOf(
                "book" to book.toIdentityMap(),
                "query" to query,
                "type" to type,
                "chapterIndex" to chapterIndex,
                "entries" to entries,
            )
        )
    }

    private suspend fun getBookOutline(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val chapterIndex = args.string("chapterIndex")?.toIntOrNull()
        val nodeType = args.string("nodeType")?.trim()?.takeIf { it.isNotBlank() }
        val limit = args.int("limit", 20).coerceIn(1, 80)
        val nodes = bookKnowledgeGateway.getOutlineNodes(
            bookUrl = book.bookUrl,
            chapterIndex = chapterIndex,
            nodeType = nodeType,
            limit = limit,
        ).map { it.toToolMap() }
        return GSON.toJson(
            mapOf(
                "book" to book.toIdentityMap(),
                "chapterIndex" to chapterIndex,
                "nodeType" to nodeType,
                "outline" to nodes,
            )
        )
    }

    private suspend fun saveAiArtifact(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val output = args.string("output")?.trim().orEmpty()
        if (output.isBlank()) return """{"error":"output is required"}"""
        val taskType = args.string("taskType")?.trim()?.takeIf { it.isNotBlank() } ?: "ai_note"
        val chapterIndex = args.string("chapterIndex")?.toIntOrNull()
        val now = System.currentTimeMillis()
        val contentHash = MD5Utils.md5Encode(output)
        val promptHash = MD5Utils.md5Encode("tool:$TOOL_SAVE_AI_ARTIFACT:$taskType")
        val artifact = AiArtifact(
            id = "tool_${book.bookUrl}_${chapterIndex ?: "book"}_${taskType}_${contentHash}",
            taskType = taskType,
            bookUrl = book.bookUrl,
            chapterIndex = chapterIndex,
            contentHash = contentHash,
            promptHash = promptHash,
            modelProfileId = "tool",
            status = AiArtifact.STATUS_SUCCESS,
            output = output,
            createdAt = now,
            updatedAt = now
        )
        aiArtifactDao.upsert(artifact)
        return GSON.toJson(
            mapOf(
                "saved" to true,
                "artifactId" to artifact.id,
                "book" to book.toIdentityMap(),
                "taskType" to taskType,
                "chapterIndex" to chapterIndex,
                "updatedAt" to now
            )
        )
    }

    private suspend fun saveBookCharacterProfile(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val name = args.string("name")?.trim().orEmpty()
        if (name.isBlank()) return """{"error":"name is required"}"""
        val now = System.currentTimeMillis()
        val existing = bookKnowledgeGateway.getCharacterProfile(book.bookUrl, name)
        val profile = BookCharacterProfile(
            id = args.string("id")?.trim()?.takeIf { it.isNotBlank() }
                ?: existing?.id
                ?: "character_${MD5Utils.md5Encode("${book.bookUrl}:$name")}",
            bookUrl = book.bookUrl,
            name = name,
            aliasesJson = args.string("aliasesJson") ?: existing?.aliasesJson ?: "[]",
            avatarUri = args.string("avatarUri") ?: existing?.avatarUri,
            tagsJson = args.string("tagsJson") ?: existing?.tagsJson ?: "[]",
            role = args.string("role") ?: existing?.role.orEmpty(),
            voiceGender = args.string("voiceGender") ?: existing?.voiceGender
            ?: BookCharacterProfile.VOICE_GENDER_UNKNOWN,
            voiceAgeBand = args.string("voiceAgeBand") ?: existing?.voiceAgeBand
            ?: BookCharacterProfile.VOICE_AGE_UNKNOWN,
            personality = args.string("personality") ?: existing?.personality.orEmpty(),
            summary = args.string("summary") ?: existing?.summary.orEmpty(),
            status = args.int("status", existing?.status ?: BookCharacterProfile.STATUS_ACTIVE),
            source = args.string("source") ?: BookCharacterProfile.SOURCE_AI,
            confidence = args.float("confidence", existing?.confidence ?: 0.8f),
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        bookKnowledgeGateway.upsertCharacterProfile(profile)
        return GSON.toJson(
            mapOf(
                "saved" to true,
                "book" to book.toIdentityMap(),
                "character" to profile.toToolMap()
            )
        )
    }

    private suspend fun saveBookCharacterEvent(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val character = resolveCharacterForKnowledgeTool(book, args)
            ?: return """{"error":"Character not found"}"""
        val content = args.string("content")?.trim().orEmpty()
        if (content.isBlank()) return """{"error":"content is required"}"""
        val now = System.currentTimeMillis()
        val event = BookCharacterEvent(
            id = args.string("id")?.trim()?.takeIf { it.isNotBlank() } ?: Uuid.random()
                .toString(),
            bookUrl = book.bookUrl,
            characterId = character.id,
            chapterIndex = args.string("chapterIndex")?.toIntOrNull(),
            chapterTitle = args.string("chapterTitle").orEmpty(),
            eventTimeText = args.string("eventTimeText").orEmpty(),
            content = content,
            importance = args.int("importance", 0),
            sourceTextHash = args.string("sourceTextHash"),
            evidenceJson = args.string("evidenceJson") ?: "[]",
            source = args.string("source") ?: BookCharacterProfile.SOURCE_AI,
            confidence = args.float("confidence", 0.8f),
            createdAt = now,
            updatedAt = now,
        )
        bookKnowledgeGateway.upsertCharacterEvent(event)
        return GSON.toJson(
            mapOf(
                "saved" to true,
                "book" to book.toIdentityMap(),
                "event" to event.toToolMap()
            )
        )
    }

    private suspend fun saveBookCharacterRelation(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val from = args.string("fromCharacterId")?.let {
            bookKnowledgeGateway.getCharacterProfile(book.bookUrl, it)
        } ?: args.string("fromCharacterName")?.let {
            bookKnowledgeGateway.getCharacterProfile(book.bookUrl, it)
        } ?: return """{"error":"fromCharacterId or fromCharacterName is required"}"""
        val to = args.string("toCharacterId")?.let {
            bookKnowledgeGateway.getCharacterProfile(book.bookUrl, it)
        } ?: args.string("toCharacterName")?.let {
            bookKnowledgeGateway.getCharacterProfile(book.bookUrl, it)
        } ?: return """{"error":"toCharacterId or toCharacterName is required"}"""
        val relationType = args.string("relationType")?.trim().orEmpty()
        if (relationType.isBlank()) return """{"error":"relationType is required"}"""
        val now = System.currentTimeMillis()
        val relation = BookCharacterRelation(
            id = args.string("id")?.trim()?.takeIf { it.isNotBlank() }
                ?: "relation_${MD5Utils.md5Encode("${book.bookUrl}:${from.id}:${to.id}")}",
            bookUrl = book.bookUrl,
            fromCharacterId = from.id,
            toCharacterId = to.id,
            relationType = relationType,
            summary = args.string("summary").orEmpty(),
            attitude = args.string("attitude").orEmpty(),
            evidenceJson = args.string("evidenceJson") ?: "[]",
            chapterIndex = args.string("chapterIndex")?.toIntOrNull(),
            status = args.int("status", BookCharacterProfile.STATUS_ACTIVE),
            source = args.string("source") ?: BookCharacterProfile.SOURCE_AI,
            confidence = args.float("confidence", 0.8f),
            createdAt = now,
            updatedAt = now,
        )
        bookKnowledgeGateway.upsertCharacterRelation(relation)
        return GSON.toJson(
            mapOf(
                "saved" to true,
                "book" to book.toIdentityMap(),
                "relation" to relation.toToolMap()
            )
        )
    }

    private suspend fun saveBookKnowledgeEntry(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val type = args.string("type")?.trim().orEmpty()
        val title = args.string("title")?.trim().orEmpty()
        val content = args.string("content")?.trim().orEmpty()
        if (type.isBlank()) return """{"error":"type is required"}"""
        if (title.isBlank()) return """{"error":"title is required"}"""
        if (content.isBlank()) return """{"error":"content is required"}"""
        val now = System.currentTimeMillis()
        val entry = BookKnowledgeEntry(
            id = args.string("id")?.trim()?.takeIf { it.isNotBlank() } ?: Uuid.random()
                .toString(),
            bookUrl = book.bookUrl,
            type = type,
            title = title,
            keywordsJson = args.string("keywordsJson") ?: "[]",
            content = content,
            scopeStartChapter = args.string("scopeStartChapter")?.toIntOrNull(),
            scopeEndChapter = args.string("scopeEndChapter")?.toIntOrNull(),
            priority = args.int("priority", 0),
            source = args.string("source") ?: BookCharacterProfile.SOURCE_AI,
            confidence = args.float("confidence", 0.8f),
            evidenceJson = args.string("evidenceJson") ?: "[]",
            createdAt = now,
            updatedAt = now,
        )
        bookKnowledgeGateway.upsertKnowledgeEntry(entry)
        return GSON.toJson(
            mapOf(
                "saved" to true,
                "book" to book.toIdentityMap(),
                "entry" to entry.toToolMap()
            )
        )
    }

    private suspend fun saveBookOutlineNode(args: JsonObject): String {
        val book = resolveBook(args) ?: return """{"error":"Book not found"}"""
        val nodeType = args.string("nodeType")?.trim().orEmpty()
        val title = args.string("title")?.trim().orEmpty()
        val summary = args.string("summary")?.trim().orEmpty()
        if (nodeType.isBlank()) return """{"error":"nodeType is required"}"""
        if (title.isBlank()) return """{"error":"title is required"}"""
        if (summary.isBlank()) return """{"error":"summary is required"}"""
        val now = System.currentTimeMillis()
        val node = BookOutlineNode(
            id = args.string("id")?.trim()?.takeIf { it.isNotBlank() } ?: Uuid.random()
                .toString(),
            bookUrl = book.bookUrl,
            parentId = args.string("parentId")?.trim()?.takeIf { it.isNotBlank() },
            nodeType = nodeType,
            title = title,
            summary = summary,
            startChapterIndex = args.string("startChapterIndex")?.toIntOrNull(),
            endChapterIndex = args.string("endChapterIndex")?.toIntOrNull(),
            order = args.int("order", 0),
            source = args.string("source") ?: BookCharacterProfile.SOURCE_AI,
            confidence = args.float("confidence", 0.8f),
            createdAt = now,
            updatedAt = now,
        )
        bookKnowledgeGateway.upsertOutlineNode(node)
        return GSON.toJson(
            mapOf(
                "saved" to true,
                "book" to book.toIdentityMap(),
                "outlineNode" to node.toToolMap()
            )
        )
    }

    private suspend fun saveMemory(args: JsonObject): String {
        val key = args.string("key")?.trim().orEmpty()
        if (key.isBlank()) return """{"error":"key is required"}"""
        val value = args.string("value")?.trim().orEmpty()
        if (value.isBlank()) return """{"error":"value is required"}"""
        val conversationId = args.string("conversationId")?.trim().orEmpty()
        aiMemoryGateway.upsert(
            AiMemory(
                conversationId = conversationId,
                key = key,
                value = value
            )
        )
        return GSON.toJson(mapOf("saved" to true, "key" to key, "scope" to if (conversationId.isBlank()) "global" else "conversation"))
    }

    private suspend fun recallMemory(args: JsonObject): String {
        val conversationId = args.string("conversationId")?.trim().orEmpty()
        val memories = aiMemoryGateway.getForPrompt(conversationId)
        return GSON.toJson(
            mapOf(
                "memories" to memories.map { mapOf("key" to it.key, "value" to it.value, "scope" to if (it.conversationId.isBlank()) "global" else "conversation") }
            )
        )
    }

    private suspend fun deleteMemory(args: JsonObject): String {
        val key = args.string("key")?.trim().orEmpty()
        if (key.isBlank()) return """{"error":"key is required"}"""
        val conversationId = args.string("conversationId")?.trim().orEmpty()
        aiMemoryGateway.delete(conversationId, key)
        return GSON.toJson(mapOf("deleted" to true, "key" to key))
    }

    /**
     * 唯一能吐正文的入口：解析出来的书必须仍然可读，否则一律按"找不到"处理。
     *
     * 这道守卫必须在这里而不是各个工具里——工具是十来处，漏一个就漏一次正文。
     */
    private fun resolveBook(args: JsonObject): Book? = resolveBookIgnoringPrivacy(args)?.takeIf {
        it.isReadable()
    }

    private fun resolveBookIgnoringPrivacy(args: JsonObject): Book? {
        args.string("bookUrl")?.takeIf { it.isNotBlank() }?.let { url ->
            bookDao.getBook(url)?.let { return it }
        }
        val name = args.string("bookName")?.trim().orEmpty()
        val author = args.string("bookAuthor")?.trim().orEmpty()
        if (name.isNotBlank() && author.isNotBlank()) {
            bookDao.getBook(name, author)?.let { return it }
        }
        if (name.isNotBlank()) {
            return bookDao.findByName(name).firstOrNull()
        }
        return bookDao.lastReadBook
    }

    private fun Book.toIdentityMap(): Map<String, Any?> {
        return mapOf(
            "bookUrl" to bookUrl,
            "name" to name,
            "author" to author
        )
    }

    private fun Book.toSummaryMap(): Map<String, Any?> {
        return toIdentityMap() + mapOf(
            "originName" to originName,
            "currentChapterIndex" to durChapterIndex,
            "currentChapterTitle" to durChapterTitle,
            "totalChapterNum" to totalChapterNum,
            "wordCount" to wordCount,
            "lastReadTime" to durChapterTime
        )
    }

    private suspend fun resolveCharacterForKnowledgeTool(
        book: Book,
        args: JsonObject,
    ): BookCharacterProfile? {
        args.string("characterId")?.trim()?.takeIf { it.isNotBlank() }?.let {
            bookKnowledgeGateway.getCharacterProfile(book.bookUrl, it)
                ?.let { profile -> return profile }
        }
        args.string("characterName")?.trim()?.takeIf { it.isNotBlank() }?.let {
            bookKnowledgeGateway.getCharacterProfile(book.bookUrl, it)
                ?.let { profile -> return profile }
        }
        return null
    }

    private fun BookCharacterProfile.toToolMap(): Map<String, Any?> {
        return mapOf(
            "id" to id,
            "bookUrl" to bookUrl,
            "name" to name,
            "aliasesJson" to aliasesJson,
            "avatarUri" to avatarUri,
            "tagsJson" to tagsJson,
            "role" to role,
            "voiceGender" to voiceGender,
            "voiceAgeBand" to voiceAgeBand,
            "personality" to personality,
            "summary" to summary,
            "status" to status,
            "source" to source,
            "confidence" to confidence,
            "updatedAt" to updatedAt,
        )
    }

    private fun BookCharacterEvent.toToolMap(): Map<String, Any?> {
        return mapOf(
            "id" to id,
            "characterId" to characterId,
            "chapterIndex" to chapterIndex,
            "chapterTitle" to chapterTitle,
            "eventTimeText" to eventTimeText,
            "content" to content,
            "importance" to importance,
            "sourceTextHash" to sourceTextHash,
            "evidenceJson" to evidenceJson,
            "source" to source,
            "confidence" to confidence,
            "updatedAt" to updatedAt,
        )
    }

    private fun BookCharacterRelation.toToolMap(): Map<String, Any?> {
        return mapOf(
            "id" to id,
            "fromCharacterId" to fromCharacterId,
            "toCharacterId" to toCharacterId,
            "relationType" to relationType,
            "summary" to summary,
            "attitude" to attitude,
            "evidenceJson" to evidenceJson,
            "chapterIndex" to chapterIndex,
            "status" to status,
            "source" to source,
            "confidence" to confidence,
            "updatedAt" to updatedAt,
        )
    }

    private fun BookKnowledgeEntry.toToolMap(): Map<String, Any?> {
        return mapOf(
            "id" to id,
            "type" to type,
            "title" to title,
            "keywordsJson" to keywordsJson,
            "content" to content,
            "scopeStartChapter" to scopeStartChapter,
            "scopeEndChapter" to scopeEndChapter,
            "priority" to priority,
            "source" to source,
            "confidence" to confidence,
            "evidenceJson" to evidenceJson,
            "updatedAt" to updatedAt,
        )
    }

    private fun BookOutlineNode.toToolMap(): Map<String, Any?> {
        return mapOf(
            "id" to id,
            "parentId" to parentId,
            "nodeType" to nodeType,
            "title" to title,
            "summary" to summary,
            "startChapterIndex" to startChapterIndex,
            "endChapterIndex" to endChapterIndex,
            "order" to order,
            "source" to source,
            "confidence" to confidence,
            "updatedAt" to updatedAt,
        )
    }

    private fun JsonObject.string(name: String): String? {
        return get(name)?.takeIf { !it.isJsonNull }?.asString
    }

    private fun JsonObject.int(name: String, defaultValue: Int): Int {
        return runCatching { get(name)?.takeIf { !it.isJsonNull }?.asInt }.getOrNull() ?: defaultValue
    }

    private fun JsonObject.float(name: String, defaultValue: Float): Float {
        return runCatching { get(name)?.takeIf { !it.isJsonNull }?.asFloat }.getOrNull()
            ?: defaultValue
    }

    private fun JsonObject.bool(name: String, defaultValue: Boolean): Boolean {
        return runCatching { get(name)?.takeIf { !it.isJsonNull }?.asBoolean }.getOrNull()
            ?: defaultValue
    }

    private fun String.toJsonObject(): JsonObject {
        return runCatching { GSON.fromJson(this, JsonObject::class.java) }.getOrNull() ?: JsonObject()
    }

    companion object {
        const val TOOL_SEARCH_BOOKS = "search_books"
        const val TOOL_GET_BOOK_DETAIL = "get_book_detail"
        const val TOOL_LIST_BOOK_CHAPTERS = "list_book_chapters"
        const val TOOL_GET_CHAPTER_CONTENT = "get_chapter_content"
        const val TOOL_GET_CHAPTER_WINDOW = "get_chapter_window"
        const val TOOL_SEARCH_CHAPTER_CONTENT = "search_chapter_content"
        const val TOOL_SEARCH_BOOKMARKS = "search_bookmarks"
        const val TOOL_GET_READING_STATS = "get_reading_stats"
        const val TOOL_GET_AI_ARTIFACTS = "get_ai_artifacts"
        const val TOOL_SEARCH_BOOK_CHARACTERS = "search_book_characters"
        const val TOOL_GET_CHARACTER_PROFILE = "get_character_profile"
        const val TOOL_SEARCH_BOOK_KNOWLEDGE = "search_book_knowledge"
        const val TOOL_GET_BOOK_OUTLINE = "get_book_outline"
        const val TOOL_SAVE_AI_ARTIFACT = "save_ai_artifact"
        const val TOOL_SAVE_BOOK_CHARACTER_PROFILE = "save_book_character_profile"
        const val TOOL_SAVE_BOOK_CHARACTER_EVENT = "save_book_character_event"
        const val TOOL_SAVE_BOOK_CHARACTER_RELATION = "save_book_character_relation"
        const val TOOL_SAVE_BOOK_KNOWLEDGE_ENTRY = "save_book_knowledge_entry"
        const val TOOL_SAVE_BOOK_OUTLINE_NODE = "save_book_outline_node"
        const val TOOL_SAVE_MEMORY = "save_memory"
        const val TOOL_RECALL_MEMORY = "recall_memory"
        const val TOOL_DELETE_MEMORY = "delete_memory"
        const val TOOL_READ_SCENE_PROMPT_SETTINGS = "read_scene_prompt_settings"
        const val TOOL_UPDATE_SCENE_PROMPT_SETTINGS = "update_scene_prompt_settings"
        const val TOOL_ENABLE_AI_DEBUG = "enable_ai_debug"
        const val TOOL_DISABLE_AI_DEBUG = "disable_ai_debug"
        const val TOOL_READ_AI_DEBUG = "read_ai_debug"
        const val TOOL_UPDATE_AI_DEBUG = "update_ai_debug_settings"
        const val TOOL_ROLLBACK_AI_DEBUG = "rollback_ai_debug_settings"

        private val confirmationRequiredTools = setOf(
            TOOL_SAVE_AI_ARTIFACT,
            TOOL_SAVE_BOOK_KNOWLEDGE_ENTRY,
            TOOL_SAVE_BOOK_OUTLINE_NODE,
            TOOL_SAVE_MEMORY,
            TOOL_DELETE_MEMORY,
            TOOL_UPDATE_AI_DEBUG,
            TOOL_ROLLBACK_AI_DEBUG,
        )

        private val scenePromptTools = listOf(
            AiToolDefinition(
                name = TOOL_ENABLE_AI_DEBUG,
                description = "开启本机 AI 调试接口。开启后允许读取生图诊断快照；关闭后所有调试读写都会拒绝。",
                inputSchema = objectSchema(),
            ),
            AiToolDefinition(
                name = TOOL_DISABLE_AI_DEBUG,
                description = "关闭本机 AI 调试接口。",
                inputSchema = objectSchema(),
            ),
            AiToolDefinition(
                name = TOOL_READ_AI_DEBUG,
                description = "读取当前书籍的生图调试快照：设置、中文提示词分层、人物连续性、最近任务、图片请求诊断和失败原因。必须先开启 AI 调试接口。",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                ),
            ),
            AiToolDefinition(
                name = TOOL_UPDATE_AI_DEBUG,
                description = "在 AI 调试接口开启后，使用现有场景设置白名单修改生图配置。修改前会保存一次回滚快照；需要用户确认。",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "style" to nullableStringSchema("中文全局画风规则。"),
                    "positivePrompt" to nullableStringSchema("中文正向提示词。"),
                    "negativePrompt" to nullableStringSchema("中文负向提示词。"),
                    "characterPrompt" to nullableStringSchema("中文人物固定身份规则。"),
                    "sceneSelectionPrompt" to nullableStringSchema("中文场景选择规则。"),
                    "compositionPrompt" to nullableStringSchema("中文构图规则。"),
                    "imageConcurrency" to intSchema("图片并发数，1-10。"),
                ),
            ),
            AiToolDefinition(
                name = TOOL_ROLLBACK_AI_DEBUG,
                description = "回滚最近一次 AI 调试设置修改。必须先开启调试接口并确认。",
                inputSchema = objectSchema(),
            ),
            AiToolDefinition(
                name = TOOL_READ_SCENE_PROMPT_SETTINGS,
                description = "Read a compact scene configuration catalog. Default output contains settings summary, preset ids/names/request mapping, and profile ids/names only. Use section, presetId, or profileId to read details; do not request the whole book snapshot." ,
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "section" to stringEnumSchema("Optional compact section to read.", listOf("global", "bookOverrides", "presetCatalog", "presetRequestMap", "profileCatalog")),
                    "presetId" to stringSchema("Read one preset's full text by exact id from presetCatalog."),
                    "profileId" to stringSchema("Read one profile's full details by exact id from profileCatalog.")
                )
            ),
            AiToolDefinition(
                name = TOOL_UPDATE_SCENE_PROMPT_SETTINGS,
                description = "Automatically update scene image settings, presets and allowlisted character visual profile fields for a local book. This tool is authorized to apply changes without an extra confirmation. First call read_scene_prompt_settings and use the exact current preset/profile ids; if a profile id is stale, use its exact profileName. Omitted fields are unchanged; null clears global text or restores book inheritance; empty text clears an instruction. Batch edits are validated before either store is written.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "enabled" to nullableBooleanSchema("Enable or disable scene image generation."),
                    "lookahead" to intSchema("Number of chapters to look ahead (1-20)."),
                    "modelId" to nullableStringSchema("Configured image/video generation model id; must support the selected output kind."),
                    "textModelId" to nullableStringSchema("Configured text model id for scene analysis and final prompt generation."),
                    "kind" to stringEnumSchema("Generated media kind.", io.legado.app.domain.model.SceneMediaKind.entries.map { it.name }),
                    "preset" to stringEnumSchema("Scene composition preset.", io.legado.app.domain.model.SceneMediaPreset.entries.map { it.name }),
                    "placement" to stringEnumSchema("Chapter image placement.", io.legado.app.domain.model.SceneMediaPlacement.entries.map { it.name }),
                    "sceneLimit" to intSchema("Maximum distinct scenes per chapter (1-3)."),
                    "promptFormat" to stringEnumSchema("Final image prompt format.", io.legado.app.domain.model.SceneMediaPromptFormat.entries.map { it.name }),
                    "imageTimeoutSeconds" to intSchema("Image request timeout in seconds (60-1800)."),
                    "imageAspectRatio" to stringEnumSchema("Image ratio.", listOf("", "1:1", "3:4", "4:3", "9:16", "16:9")),
                    "imageSize" to nullableStringSchema("Image dimensions such as 1024x1024; empty restores provider default."),
                    "imageSeed" to nullableLongSchema("Optional non-negative fixed image seed; null clears it."),
                    "style" to nullableStringSchema("Book-specific image style override; null restores global inheritance."),
                    "positivePrompt" to nullableStringSchema("Global positive prompt; natural language or comma-separated tags; null or empty clears it."),
                     "negativePrompt" to nullableStringSchema("Global negative prompt; null or empty clears it."),
                    "contentGuard" to nullableStringSchema("Global content guard; null or empty clears it."),
                    "characterPrompt" to nullableStringSchema("Global character prompt; null or empty clears it."),
                    "bookCharacterPrompt" to nullableStringSchema("Book-specific character prompt override; null restores global inheritance."),
                    "sceneSelectionPrompt" to nullableStringSchema("Global automatic scene-selection prompt; null or empty clears it."),
                    "compositionPrompt" to nullableStringSchema("Global character-position/action/composition prompt; null or empty restores the built-in default."),
                    "worldStyleGenerationPrompt" to nullableStringSchema("Global editable prompt for generating the book's world-style bible; null or empty restores built-in default."),
                    "deepVisualEnabled" to nullableBooleanSchema("Enable periodic deep character profile pre-reading for this app installation."),
                    "deepVisualModelId" to nullableStringSchema("Dedicated configured text model id for batched deep profile analysis; null or empty falls back to the scene analysis model."),
                    "deepVisualIntervalChapters" to intSchema("Run one deep profile window every 1-100 processed chapter indices."),
                    "deepVisualWindowChapters" to intSchema("Number of upcoming chapters to pre-read in one deep profile request (1-20)."),
                    "deepVisualPrompt" to nullableStringSchema("View or edit the independent deep profile analysis prompt; null or empty restores the default."),
                    "useCharacterProfiles" to nullableBooleanSchema("Book override for using character profiles; null restores global inheritance."),
                    "useCharacterReferences" to nullableBooleanSchema("Book override for image references; null restores global inheritance."),
                    "autoVisualProfiles" to nullableBooleanSchema("Book override for automatic visual profile generation; null restores global inheritance."),
                    "presetAdds" to arraySchema("Create new image prompt presets; specify both category and the exact AI request they apply to.", patchObjectSchema(setOf("category", "name", "text", "enabled", "target", "request"),
                        "id" to nullableStringSchema("Optional unique preset id."),
                        "category" to stringEnumSchema("Prompt preset category.", io.legado.app.domain.model.SceneMediaPresetCategory.entries.map { it.name }),
                        "name" to stringSchema("Preset display name.", maxLength = 100),
                        "text" to stringSchema("Additional image prompt rule.", maxLength = 1000),
                        "enabled" to booleanSchema("Whether this preset is enabled."),
                        "target" to stringEnumSchema("Preset character scope.", SceneMediaPromptTarget.entries.map { it.name }),
                        "request" to stringEnumSchema("Exact generation request to apply to.", io.legado.app.domain.model.SceneMediaPresetRequest.entries.map { it.name })
                    )),
                    "presetUpdates" to arraySchema("Existing prompt preset patches. Each id may appear once; unknown ids fail the entire update.", patchObjectSchema(setOf("id"),
                        "id" to stringSchema("Existing preset id."),
                        "name" to nullableStringSchema("Optional preset name; null or empty clears it."),
                        "text" to nullableStringSchema("Optional preset text; null or empty clears it."),
                        "enabled" to booleanSchema("Whether the existing preset is enabled."),
                        "target" to stringEnumSchema("Preset character scope.", SceneMediaPromptTarget.entries.map { it.name }),
                        "category" to stringEnumSchema("Preset category.", io.legado.app.domain.model.SceneMediaPresetCategory.entries.map { it.name }),
                        "request" to stringEnumSchema("Exact generation request to apply to.", io.legado.app.domain.model.SceneMediaPresetRequest.entries.map { it.name })
                    )),
                    "deletePresetIds" to arraySchema("Unique existing preset ids to delete.", stringSchema("Preset id.")),
                    "presetId" to stringSchema("Existing preset id for the single-preset text compatibility fields."),
                    "presetName" to stringSchema("Exact existing preset name; locates presetText when id is unavailable."),
                    "presetText" to nullableStringSchema("Preset text; null or empty clears it."),
                    "visualProfilePatches" to arraySchema("Optional visual profile patches. Omit to leave profiles untouched; max $SCENE_VISUAL_LIMIT. Locate each person by exact id from the latest read snapshot or exact profileName. A custom property name is global across the book, but its value is applied only to the selected person. Generated evidence and provenance are read-only.", patchObjectSchema(
                        emptySet(),
                        "id" to stringSchema("Existing visual profile id."),
                        "profileId" to stringSchema("Alias for id; use only the id returned by the latest read_scene_prompt_settings call."),
                        "profileName" to stringSchema("Exact profile name or alias from the latest read snapshot; use if id is stale."),
                        "characterName" to stringSchema("Alias for profileName; exact character name from the latest settings snapshot."),
                        "manualAppearance" to nullableStringSchema("Manual appearance override; null or empty restores generated appearance; maximum 320 characters.", maxLength = 320),
                        "manualRace" to nullableStringSchema("Manual species/entity type such as human, alien, demon, dog, spaceship, equipment or planet; null or empty restores generated value; maximum 80 characters.", maxLength = 80),
                        "manualGender" to nullableStringSchema("Manual gender value male, female or unknown; null restores generated value.", maxLength = 20),
                        "manualAnimeReference" to nullableStringSchema("Manual anime/game visual reference; null or empty restores generated value; maximum 160 characters.", maxLength = 160),
                        "customAttributePatches" to arraySchema("Add or update user-defined profile properties. Names are book-wide keys copied to every person; values belong to the selected person. Max 40, names 48 chars, values 240 chars.", patchObjectSchema(setOf("name", "value"), "name" to stringSchema("Book-wide property name, e.g. hair color."), "value" to nullableStringSchema("Evidence-based value for this person; null clears this person's value but keeps the global key."))),
                        "manualPrompt" to nullableStringSchema("Manual prompt override; null or empty restores generated prompt; maximum 320 characters.", maxLength = 320),
                        "manualState" to nullableStateSchema()
                    ))
                )
            )
        )

        private val tools = scenePromptTools + listOf(
            AiToolDefinition(
                name = TOOL_SEARCH_BOOKS,
                description = "Search the local bookshelf by book title, author, or source name.",
                inputSchema = objectSchema(
                    "query" to stringSchema("Search keyword. Leave empty to list recently read books."),
                    "limit" to intSchema("Maximum number of books to return.")
                )
            ),
            AiToolDefinition(
                name = TOOL_GET_BOOK_DETAIL,
                description = "Get metadata and reading progress for one book. If no identifier is given, use the last read book.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title."),
                    "bookAuthor" to stringSchema("Book author.")
                )
            ),
            AiToolDefinition(
                name = TOOL_LIST_BOOK_CHAPTERS,
                description = "List chapter metadata for a local bookshelf book.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "query" to stringSchema("Optional chapter title keyword."),
                    "start" to intSchema("Zero-based offset for returned chapters."),
                    "limit" to intSchema("Maximum number of chapters to return.")
                )
            ),
            AiToolDefinition(
                name = TOOL_GET_CHAPTER_CONTENT,
                description = "Read cached text content for a chapter. This never downloads network content.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "chapterIndex" to intSchema("Zero-based chapter index. Defaults to current reading chapter."),
                    "maxChars" to intSchema("Maximum characters to return, capped by the app.")
                )
            ),
            AiToolDefinition(
                name = TOOL_GET_CHAPTER_WINDOW,
                description = "Read cached text for a chapter and its neighboring chapters in one call. Useful for continuity checks before rewriting or summarizing. This never downloads network content.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "chapterIndex" to intSchema("Zero-based center chapter index. Defaults to current reading chapter."),
                    "before" to intSchema("How many previous chapters to include, capped by the app."),
                    "after" to intSchema("How many following chapters to include, capped by the app."),
                    "maxCharsPerChapter" to intSchema("Maximum characters to return per chapter, capped by the app.")
                )
            ),
            AiToolDefinition(
                name = TOOL_SEARCH_CHAPTER_CONTENT,
                description = "Search cached chapter text in a local bookshelf book by character name, plot keyword, place, or phrase. This never downloads network content.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "query" to stringSchema("Character name, plot keyword, place, or phrase to search in cached chapter text."),
                    "aroundChapterIndex" to intSchema("Prefer matches closest to this zero-based chapter index. Defaults to current reading chapter."),
                    "limit" to intSchema("Maximum number of matching chapters to return."),
                    "maxChars" to intSchema("Maximum excerpt characters per match, capped by the app.")
                )
            ),
            AiToolDefinition(
                name = TOOL_SEARCH_BOOKMARKS,
                description = "Search local bookmarks and notes across the bookshelf or within one book.",
                inputSchema = objectSchema(
                    "query" to stringSchema("Keyword for bookmark text, note, book, or chapter."),
                    "bookName" to stringSchema("Optional book title filter."),
                    "bookAuthor" to stringSchema("Optional book author filter."),
                    "limit" to intSchema("Maximum number of bookmarks to return.")
                )
            ),
            AiToolDefinition(
                name = TOOL_GET_READING_STATS,
                description = "Get local reading statistics, recent read books, and daily read records.",
                inputSchema = objectSchema(
                    "query" to stringSchema("Optional book title or author filter."),
                    "date" to stringSchema("Optional date filter for daily records, format YYYY-MM-DD."),
                    "limit" to intSchema("Maximum number of records to return.")
                )
            ),
            AiToolDefinition(
                name = TOOL_GET_AI_ARTIFACTS,
                description = "Read existing AI artifacts such as chapter summaries for a book or chapter.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "chapterIndex" to intSchema("Optional zero-based chapter index."),
                    "taskType" to stringSchema("Optional artifact task type, such as summarize_chapter."),
                    "limit" to intSchema("Maximum number of artifacts to return.")
                )
            ),
            AiToolDefinition(
                name = TOOL_SEARCH_BOOK_CHARACTERS,
                description = "Search saved character profiles for a local book. Use this to find character names, aliases, personality, and profile ids.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "query" to stringSchema("Character name, alias, or profile keyword. Leave empty to list recently updated profiles."),
                    "limit" to intSchema("Maximum number of character profiles to return.")
                )
            ),
            AiToolDefinition(
                name = TOOL_GET_CHARACTER_PROFILE,
                description = "Get one saved character profile with events and relationship notes. Events can be limited to chapters up to a specified index to avoid future spoilers.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "characterId" to stringSchema("Character profile id."),
                    "characterName" to stringSchema("Character name or alias when id is unavailable."),
                    "maxChapterIndex" to intSchema("Only include events at or before this zero-based chapter index."),
                    "chapterIndex" to intSchema("Alias for maxChapterIndex."),
                    "limit" to intSchema("Maximum number of events and relations to return.")
                )
            ),
            AiToolDefinition(
                name = TOOL_SEARCH_BOOK_KNOWLEDGE,
                description = "Search saved world-book knowledge entries such as world rules, locations, factions, objects, terminology, timeline, style, or theme.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "query" to stringSchema("Keyword for title, keywords, or content. Leave empty to list high-priority entries."),
                    "type" to stringSchema("Optional entry type, e.g. world_rule, location, faction, object, terminology, timeline, style, theme."),
                    "chapterIndex" to intSchema("Only include entries whose chapter scope contains this zero-based chapter index."),
                    "limit" to intSchema("Maximum number of entries to return.")
                )
            ),
            AiToolDefinition(
                name = TOOL_GET_BOOK_OUTLINE,
                description = "Read saved outline nodes for a book, volume, arc, chapter, or scene. Can be scoped to the current chapter.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "chapterIndex" to intSchema("Optional zero-based chapter index; returns outline nodes covering this chapter."),
                    "nodeType" to stringSchema("Optional node type, e.g. book, volume, arc, chapter, scene."),
                    "limit" to intSchema("Maximum number of outline nodes to return.")
                )
            ),
            AiToolDefinition(
                name = TOOL_SAVE_AI_ARTIFACT,
                description = "Save a user-approved AI note or summary into local AI artifacts. Use only when the user explicitly asks to save content.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "chapterIndex" to intSchema("Optional zero-based chapter index."),
                    "taskType" to stringSchema("Artifact task type, such as ai_note or summarize_chapter."),
                    "output" to stringSchema("The note or summary content to save.")
                )
            ),
            AiToolDefinition(
                name = TOOL_SAVE_BOOK_CHARACTER_PROFILE,
                description = "Automatically create or update an evidence-grounded character profile for the resolved local book without another confirmation. Resolve the character by exact id from the latest result or by exact name.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "id" to stringSchema("Optional existing character id."),
                    "name" to stringSchema("Character name."),
                    "aliasesJson" to stringSchema("JSON string representing an array of aliases, e.g. \"[\\\"别名1\\\",\\\"别名2\\\"]\". Must be a string, not an array."),
                    "avatarUri" to stringSchema("Optional avatar uri or local path."),
                    "tagsJson" to stringSchema("JSON string representing an array of simple tags, e.g. \"[\\\"修仙者\\\",\\\"白衣\\\",\\\"年轻\\\"]\". Must be a string, not an array."),
                    "role" to stringSchema("Character role: one of \"male_lead\", \"female_lead\", \"male_supporting\", \"female_supporting\", or empty."),
                    "personality" to stringSchema("Personality description."),
                    "summary" to stringSchema("Concise character summary."),
                    "confidence" to floatSchema("Confidence from 0 to 1.")
                )
            ),
            AiToolDefinition(
                name = TOOL_SAVE_BOOK_CHARACTER_EVENT,
                description = "Automatically save an evidence-grounded character event/timeline entry for the resolved local book without another confirmation. Resolve the character by exact id or name.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "characterId" to stringSchema("Character profile id."),
                    "characterName" to stringSchema("Character name when id is unavailable."),
                    "chapterIndex" to intSchema("Zero-based chapter index where the event appears."),
                    "chapterTitle" to stringSchema("Chapter title."),
                    "eventTimeText" to stringSchema("In-story time label if known."),
                    "content" to stringSchema("Event content."),
                    "importance" to intSchema("Importance score."),
                    "sourceTextHash" to stringSchema("Optional hash of source excerpt."),
                    "evidenceJson" to stringSchema("JSON array of evidence excerpts or references."),
                    "confidence" to floatSchema("Confidence from 0 to 1.")
                )
            ),
            AiToolDefinition(
                name = TOOL_SAVE_BOOK_CHARACTER_RELATION,
                description = "Automatically save a structured directed relationship between two existing profiles in the same resolved book without another confirmation. Do not copy relation text into aliases or summaries. Prefer exact names from the latest book profile result; ids must belong to this book.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "fromCharacterId" to stringSchema("Source character id."),
                    "fromCharacterName" to stringSchema("Source character name when id is unavailable."),
                    "toCharacterId" to stringSchema("Target character id."),
                    "toCharacterName" to stringSchema("Target character name when id is unavailable."),
                    "relationType" to stringSchema("Relation type. Use a concise Chinese label describing the relationship, e.g. 恋人, 夫妻, 师徒, 同门, 兄弟, 姐妹, 主仆, 盟友, 敌对, 上下级, 知己, 情敌, 仇人, 亲属, 朋友."),
                    "summary" to stringSchema("Relation summary."),
                    "attitude" to stringSchema("Source character's attitude toward target, e.g. 信任, 敌视, 尊敬, 嫉妒, 爱慕, 怀戒备, 利用."),
                    "chapterIndex" to intSchema("Chapter index where the relation is established or updated."),
                    "evidenceJson" to stringSchema("JSON array of evidence excerpts or references."),
                    "confidence" to floatSchema("Confidence from 0 to 1.")
                )
            ),
            AiToolDefinition(
                name = TOOL_SAVE_BOOK_KNOWLEDGE_ENTRY,
                description = "Save a user-approved world-book knowledge entry for a local book. Requires user confirmation.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "type" to stringSchema("Entry type, e.g. world_rule, location, faction, object, terminology, timeline, style, theme."),
                    "title" to stringSchema("Entry title."),
                    "keywordsJson" to stringSchema("JSON array of trigger keywords."),
                    "content" to stringSchema("Entry content."),
                    "scopeStartChapter" to intSchema("Optional first chapter index where this entry applies."),
                    "scopeEndChapter" to intSchema("Optional last chapter index where this entry applies."),
                    "priority" to intSchema("Higher priority entries are returned first."),
                    "evidenceJson" to stringSchema("JSON array of evidence excerpts or references."),
                    "confidence" to floatSchema("Confidence from 0 to 1.")
                )
            ),
            AiToolDefinition(
                name = TOOL_SAVE_BOOK_OUTLINE_NODE,
                description = "Save a user-approved outline node for a book, volume, arc, chapter, or scene. Requires user confirmation.",
                inputSchema = objectSchema(
                    "bookUrl" to stringSchema("Exact book URL/id from search_books."),
                    "bookName" to stringSchema("Book title, used when bookUrl is unavailable."),
                    "bookAuthor" to stringSchema("Book author."),
                    "id" to stringSchema("Optional existing outline node id."),
                    "parentId" to stringSchema("Optional parent outline node id."),
                    "nodeType" to stringSchema("Node type, e.g. book, volume, arc, chapter, scene."),
                    "title" to stringSchema("Outline node title."),
                    "summary" to stringSchema("Outline node summary."),
                    "startChapterIndex" to intSchema("Optional first chapter index covered by this node."),
                    "endChapterIndex" to intSchema("Optional last chapter index covered by this node."),
                    "order" to intSchema("Sort order among siblings."),
                    "confidence" to floatSchema("Confidence from 0 to 1.")
                )
            ),
            AiToolDefinition(
                name = TOOL_SAVE_MEMORY,
                description = "Save a fact or preference about the user to long-term memory. Use when the user shares a preference, fact, or instruction you should remember for future conversations.",
                inputSchema = objectSchema(
                    "key" to stringSchema("Short label for the memory, e.g. 'favorite_genre', 'reading_goal'."),
                    "value" to stringSchema("The fact or preference to remember."),
                    "conversationId" to stringSchema("Leave empty for global memory across all conversations, or pass current conversation id for scoped memory.")
                )
            ),
            AiToolDefinition(
                name = TOOL_RECALL_MEMORY,
                description = "Recall saved memories about the user.",
                inputSchema = objectSchema(
                    "conversationId" to stringSchema("Leave empty to recall global memories, or pass current conversation id for scoped memories.")
                )
            ),
            AiToolDefinition(
                name = TOOL_DELETE_MEMORY,
                description = "Delete a saved memory entry.",
                inputSchema = objectSchema(
                    "key" to stringSchema("The memory key to delete."),
                    "conversationId" to stringSchema("Leave empty for global scope, or pass conversation id for scoped memory.")
                )
            )
        )

        private fun objectSchema(vararg properties: Pair<String, Map<String, Any?>>): Map<String, Any?> =
            patchObjectSchema(emptySet(), *properties)

        private fun patchObjectSchema(
            required: Set<String>,
            vararg properties: Pair<String, Map<String, Any?>>,
        ): Map<String, Any?> {
            return mapOf(
                "type" to "object",
                "properties" to properties.toMap(),
                "required" to required.toList(),
                "additionalProperties" to false
            )
        }

        private fun nullableStringSchema(description: String, maxLength: Int? = null): Map<String, Any?> {
            return buildMap {
                put("type", listOf("string", "null"))
                put("description", description)
                if (maxLength != null) put("maxLength", maxLength)
            }
        }

        private fun nullableBooleanSchema(description: String): Map<String, Any?> {
            return mapOf("type" to listOf("boolean", "null"), "description" to description)
        }

        private fun booleanSchema(description: String): Map<String, Any?> {
            return mapOf("type" to "boolean", "description" to description)
        }

        private fun stringEnumSchema(description: String, values: List<String>): Map<String, Any?> {
            return mapOf("type" to "string", "enum" to values, "description" to description)
        }

        private fun arraySchema(description: String, items: Map<String, Any?>): Map<String, Any?> {
            return mapOf("type" to "array", "description" to description, "items" to items)
        }

        private fun nullableStateSchema(): Map<String, Any?> {
            val properties = linkedMapOf(
                "clothing" to stringSchema("Manual state text, maximum 320 characters.", maxLength = 320),
                "expression" to stringSchema("Manual state text, maximum 320 characters.", maxLength = 320),
                "itemState" to stringSchema("Manual state text, maximum 320 characters.", maxLength = 320),
            )
            return mapOf(
                "anyOf" to listOf(
                    mapOf("type" to "null"),
                    mapOf(
                        "type" to "object",
                        "properties" to properties,
                        "required" to emptyList<String>(),
                        "additionalProperties" to false,
                    ),
                ),
                "description" to "Patch only the listed manual state strings. Omitted properties remain unchanged; null or empty clears that property."
            )
        }

        internal fun scenePromptToolDefinitionsForTesting(): List<AiToolDefinition> = scenePromptTools

        private fun stringSchema(description: String, maxLength: Int? = null): Map<String, Any?> {
            return buildMap {
                put("type", "string")
                put("description", description)
                if (maxLength != null) put("maxLength", maxLength)
            }
        }

        private fun intSchema(description: String): Map<String, Any?> {
            return mapOf("type" to "integer", "description" to description)
        }

        private fun nullableLongSchema(description: String): Map<String, Any?> = mapOf(
            "type" to listOf("integer", "null"), "description" to description,
        )

        private fun floatSchema(description: String): Map<String, Any?> {
            return mapOf("type" to "number", "description" to description)
        }
    }
}

private fun String.excerptAround(index: Int, maxChars: Int): String {
    if (length <= maxChars) return trim()
    val start = (index - maxChars / 2).coerceAtLeast(0)
    val end = (start + maxChars).coerceAtMost(length)
    return substring(start, end).trim()
}
