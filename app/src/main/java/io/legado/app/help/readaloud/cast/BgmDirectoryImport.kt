package io.legado.app.help.readaloud.cast

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.room.withTransaction
import io.legado.app.data.appDb
import io.legado.app.data.entities.BgmPoolEntity
import io.legado.app.data.entities.BgmPoolGroupEntity
import io.legado.app.data.entities.BgmPoolMember
import io.legado.app.data.entities.BgmTrackEntity
import io.legado.app.utils.externalFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

internal object BgmDirectoryImport {
    private val mutex = Mutex()
    private val projection = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)

    suspend fun import(context: Context, tree: Uri): BgmPoolStore.ImportResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val resolver = context.contentResolver
            val authority = requireNotNull(tree.authority)
            val rootId = DocumentsContract.getTreeDocumentId(tree)
            if (resolver.persistedUriPermissions.none { it.uri == tree && it.isReadPermission }) {
                resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val folders = scan(resolver, tree, rootId)
            importFolders(context, tree, authority, rootId, folders)
        }
    }

    private data class Staged(val file: File, val durationMs: Long, val sizeBytes: Long)

    private suspend fun scan(resolver: ContentResolver, tree: Uri, rootId: String): List<BgmDirectoryLayout.Folder> {
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, rootId)
        val rootEntry = query(resolver, root).singleOrNull()
            ?.takeIf { it.mime == Document.MIME_TYPE_DIR } ?: throw IOException("Folder unavailable")
        return BgmDirectoryLayout.scan(rootEntry, Document.MIME_TYPE_DIR) { entry ->
            query(resolver, DocumentsContract.buildChildDocumentsUriUsingTree(tree, entry.id))
        }
    }

    private suspend fun query(resolver: ContentResolver, uri: Uri): List<BgmDirectoryLayout.Entry> {
        currentCoroutineContext().ensureActive()
        return resolver.query(uri, projection, null, null, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
            val nameColumn = cursor.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
            val mimeColumn = cursor.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
            buildList {
                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    add(BgmDirectoryLayout.Entry(cursor.getString(idColumn), cursor.getString(nameColumn).orEmpty(), cursor.getString(mimeColumn)))
                }
                if (cursor.extras.getString(DocumentsContract.EXTRA_ERROR) != null ||
                    cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING)
                ) throw IOException("Folder listing incomplete")
            }
        } ?: throw IOException("Folder listing unavailable")
    }

    private suspend fun importFolders(
        context: Context,
        tree: Uri,
        authority: String,
        rootId: String,
        folders: List<BgmDirectoryLayout.Folder>,
    ): BgmPoolStore.ImportResult {
        val dao = appDb.bgmPoolDao
        fun trackId(entry: BgmDirectoryLayout.Entry) = BgmDirectoryLayout.id("bgm-track", authority, entry.id)
        fun groupId(documentId: String) = BgmDirectoryLayout.id("bgm-group", authority, rootId, documentId)
        fun poolId(documentId: String) = BgmDirectoryLayout.id("bgm-pool", authority, rootId, documentId)
        val existingIds = dao.getAll().mapTo(mutableSetOf()) { it.id }
        val staged = mutableMapOf<String, Staged>()
        val files = mutableSetOf<File>()
        val retained = mutableSetOf<File>()
        val targetDir = File(context.externalFiles, BgmPoolStore.DIR)
        var committed = false
        try {
            for (entry in folders.flatMap { it.tracks }.distinctBy { it.id }) {
                val id = trackId(entry)
                if (id in existingIds) continue
                currentCoroutineContext().ensureActive()
                val extension = entry.name.substringAfterLast('.', "").takeIf {
                    it.length in 1..8 && it.all { char -> char.isLetterOrDigit() }
                } ?: "audio"
                targetDir.mkdirs()
                val target = File(targetDir, "${UUID.randomUUID()}.$extension")
                files += target
                val source = DocumentsContract.buildDocumentUriUsingTree(tree, entry.id)
                val input = context.contentResolver.openInputStream(source) ?: throw IOException("Audio unavailable")
                input.use {
                    target.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
                val size = target.length()
                if (size > 0) staged[id] = Staged(target, BgmPoolStore.readDuration(target), size)
            }
            currentCoroutineContext().ensureActive()
            // Finish the database-only commit and record its result before cancellation can clean up the files.
            return withContext(NonCancellable) {
                appDb.withTransaction {
                    val groups = dao.getGroups().associateBy { it.id }.toMutableMap()
                    val groupNames = groups.values.groupBy { it.parentId }.mapValuesTo(mutableMapOf()) { (_, siblings) ->
                        siblings.mapTo(mutableSetOf()) { it.name }
                    }
                    val groupOrder = groups.values.groupBy { it.parentId }.mapValuesTo(mutableMapOf()) { (_, siblings) ->
                        siblings.maxOf { it.order }
                    }
                    val pools = dao.getPools().associateBy { it.id }.toMutableMap()
                    val poolNames = pools.values.mapTo(mutableSetOf()) { it.name }
                    val poolOrder = pools.values.groupBy { it.groupId }.mapValuesTo(mutableMapOf()) { (_, siblings) ->
                        siblings.maxOf { it.order }
                    }
                    val tracks = dao.getAll()
                    val trackIds = tracks.mapTo(mutableSetOf()) { it.id }
                    val trackNames = tracks.mapTo(mutableSetOf()) { it.name }
                    var trackOrder = tracks.maxOfOrNull { it.order } ?: 0
                    var added = 0
                    var skipped = 0
                    for (folder in folders) {
                        val group = groupId(folder.entry.id)
                        val pool = poolId(folder.entry.id)
                        val name = folder.entry.name
                        if (group !in groups) {
                            val parent = folder.parentId?.let(::groupId).orEmpty()
                            val names = groupNames.getOrPut(parent) { mutableSetOf() }
                            val label = BgmDirectoryLayout.uniqueName(name, names, BgmPoolStore.MAX_GROUP_NAME)
                            val order = (groupOrder[parent] ?: 0) + 1
                            val row = BgmPoolGroupEntity(id = group, name = label, parentId = parent, order = order)
                            dao.insertGroup(row)
                            groups[group] = row
                            names += label
                            groupOrder[parent] = order
                        }
                        val members = folder.tracks.mapNotNull { entry ->
                            val id = trackId(entry)
                            if (id in trackIds) {
                                skipped++
                            } else {
                                val stagedTrack = staged[id] ?: run {
                                    skipped++
                                    return@mapNotNull null
                                }
                                val label = BgmDirectoryLayout.uniqueName(entry.name.substringBeforeLast('.'), trackNames)
                                trackOrder += 10
                                dao.insert(BgmTrackEntity(
                                    id = id, name = label, path = stagedTrack.file.absolutePath,
                                    durationMs = stagedTrack.durationMs, sizeBytes = stagedTrack.sizeBytes, order = trackOrder,
                                ))
                                retained += stagedTrack.file
                                trackNames += label
                                trackIds += id
                                added++
                            }
                            BgmPoolMember(pool, id)
                        }
                        if (members.isEmpty()) continue
                        if (pool !in pools) {
                            val label = BgmDirectoryLayout.uniqueName(name, poolNames, BgmPoolStore.MAX_NAME)
                            val order = (poolOrder[group] ?: 0) + 1
                            val row = BgmPoolEntity(id = pool, name = label, groupId = group, order = order)
                            dao.insertPool(row)
                            pools[pool] = row
                            poolNames += label
                            poolOrder[group] = order
                        }
                        dao.insertMembers(members)
                    }
                    BgmPoolStore.ImportResult(added, skipped)
                }.also { committed = true }
            }
        } finally {
            files.forEach { file -> if (!committed || file !in retained) file.delete() }
        }
    }
}
