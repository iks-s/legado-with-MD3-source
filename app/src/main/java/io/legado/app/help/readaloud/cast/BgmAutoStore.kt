package io.legado.app.help.readaloud.cast

import android.content.Context
import splitties.init.appCtx

/** Separate completion ledger for automatic AI background-music assignment. */
object BgmAutoStore {
    private val prefs by lazy { appCtx.getSharedPreferences("ai_cast_auto_bgm", Context.MODE_PRIVATE) }
    private fun key(bookUrl: String, index: Int, chapterUrl: String) = "$bookUrl\n$index\n$chapterUrl"

    fun isComplete(bookUrl: String, index: Int, chapterUrl: String): Boolean =
        prefs.getString(key(bookUrl, index, chapterUrl), null) == "done"

    fun markComplete(bookUrl: String, index: Int, chapterUrl: String) {
        prefs.edit().putString(key(bookUrl, index, chapterUrl), "done").apply()
    }

    fun forgetChapter(bookUrl: String, index: Int) {
        val prefix = "$bookUrl\n$index\n"
        prefs.edit().also { editor -> prefs.all.keys.filter { it.startsWith(prefix) }.forEach(editor::remove) }.apply()
    }
}
