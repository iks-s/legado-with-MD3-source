package io.legado.app.help.readaloud.cast

import java.util.UUID

/** Source identities use provider document IDs, which are independent of display names. */
internal object BgmDirectoryLayout {
    data class Entry(val id: String, val name: String, val mime: String?)
    data class Folder(val entry: Entry, val parentId: String?, val tracks: List<Entry>)

    suspend fun scan(
        root: Entry,
        directoryMime: String,
        listChildren: suspend (Entry) -> List<Entry>,
    ): List<Folder> {
        val pending = ArrayDeque<Pair<String?, Entry>>()
        pending.addLast(null to root)
        val visited = mutableSetOf<String>()
        val folders = mutableListOf<Folder>()
        while (pending.isNotEmpty()) {
            val (parentId, entry) = pending.removeLast()
            if (!visited.add(entry.id)) continue
            val children = listChildren(entry).sortedWith(compareBy({ it.name }, { it.id }))
            val (directories, files) = children.partition { it.mime == directoryMime }
            val tracks = files.filter { isAudio(it.name, it.mime) }.distinctBy { it.id }
            folders += Folder(entry, parentId, tracks)
            directories.asReversed().forEach { pending.addLast(entry.id to it) }
        }
        return folders
    }
    fun id(vararg parts: String): String = UUID.nameUUIDFromBytes(
        parts.joinToString("") { "${it.length}:$it" }.encodeToByteArray()
    ).toString()

    fun isAudio(name: String, mime: String?): Boolean {
        if (mime?.startsWith("audio/", ignoreCase = true) == true) return true
        if (mime != null && mime !in genericMimeTypes) return false
        return name.substringAfterLast('.', "").lowercase() in audioExtensions
    }

    fun uniqueName(name: String, used: Set<String>, limit: Int = Int.MAX_VALUE): String {
        val base = name.replace('/', '／').trim().ifEmpty { "♪" }
        fun prefix(length: Int) = base.take(length).dropLastWhile { it.isHighSurrogate() }
        val first = prefix(limit)
        if (first !in used) return first
        var index = 2
        while (true) {
            val suffix = " ($index)"
            val candidate = prefix(limit - suffix.length) + suffix
            if (candidate !in used) return candidate
            index++
        }
    }

    private val genericMimeTypes = setOf("application/octet-stream", "application/ogg", "application/x-ogg", "")
    private val audioExtensions = setOf(
        "aac", "ac3", "aif", "aiff", "alac", "amr", "ape", "caf", "flac", "m4a", "m4b", "mid", "midi",
        "mp2", "mp3", "oga", "ogg", "opus", "wav", "wave", "wma",
    )
}
