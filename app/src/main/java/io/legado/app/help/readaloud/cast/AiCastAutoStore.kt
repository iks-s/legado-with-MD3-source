package io.legado.app.help.readaloud.cast

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import splitties.init.appCtx

/** Automatic casting preferences and completion ledger are independent of reader configuration. */
object AiCastAutoStore {
    data class Settings(
        val enabled: Boolean = false,
        val readingEnabled: Boolean = false,
        val aheadChapters: Int = 5,
        val presetId: String = "",
        val assignBgm: Boolean = false,
    )

    private val prefs by lazy { appCtx.getSharedPreferences("ai_cast_auto", Context.MODE_PRIVATE) }
    private val mutableSettings by lazy {
        MutableStateFlow(Settings(
            enabled = prefs.getBoolean("enabled", false),
            readingEnabled = prefs.getBoolean("readingEnabled", false),
            aheadChapters = prefs.getInt("aheadChapters", 5).coerceIn(0, 100),
            presetId = prefs.getString("presetId", "").orEmpty(),
            assignBgm = prefs.getBoolean("assignBgm", false),
        ))
    }
    val settings get() = mutableSettings.asStateFlow()

    @Synchronized
    fun update(transform: (Settings) -> Settings) {
        val next = transform(mutableSettings.value).let { it.copy(aheadChapters = it.aheadChapters.coerceIn(0, 100)) }
        prefs.edit().putBoolean("enabled", next.enabled).putBoolean("readingEnabled", next.readingEnabled).putInt("aheadChapters", next.aheadChapters)
            .putString("presetId", next.presetId).putBoolean("assignBgm", next.assignBgm).apply()
        mutableSettings.value = next
    }

    // Include the chapter URL so a replaced/reordered catalogue cannot reuse another chapter's result.
    private fun key(bookUrl: String, index: Int, chapterUrl: String) = "$bookUrl\n$index\n$chapterUrl"

    fun isComplete(bookUrl: String, index: Int, chapterUrl: String): Boolean =
        prefs.getString(key(bookUrl, index, chapterUrl), null) == "done"

    fun wasStarted(bookUrl: String, index: Int, chapterUrl: String): Boolean =
        prefs.contains(key(bookUrl, index, chapterUrl))

    fun markStarted(bookUrl: String, index: Int, chapterUrl: String) {
        prefs.edit().putString(key(bookUrl, index, chapterUrl), "pending").apply()
    }

    fun markComplete(bookUrl: String, index: Int, chapterUrl: String) {
        prefs.edit().putString(key(bookUrl, index, chapterUrl), "done").apply()
    }

    fun forgetChapter(bookUrl: String, index: Int) {
        val prefix = "$bookUrl\n$index\n"
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(prefix) }.forEach(editor::remove)
        editor.apply()
    }
}
