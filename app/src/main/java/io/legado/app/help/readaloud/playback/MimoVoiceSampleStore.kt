package io.legado.app.help.readaloud.playback

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream
import java.io.BufferedInputStream

data class MimoVoiceSample(
    val ref: String,
    val name: String,
    val mimeType: String,
    val gender: String = "",
    val age: String = "",
    val trait: String = "",
    val scene: String = "",
)

data class MimoVoiceMetadata(
    val name: String,
    val gender: String,
    val age: String,
    val trait: String,
    val scene: String,
)

/** Keeps clone references private to the app; only a bounded sample is loaded for each request. */
class MimoVoiceSampleStore(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val directory = File(appContext.filesDir, "mimo-tts-voice-samples")
    private val catalog by lazy { loadCatalog() }

    fun store(uri: Uri): MimoVoiceSample {
        val name = displayName(uri)
        val sourceMime = resolver.getType(uri).orEmpty().lowercase()
        val extension = when {
            sourceMime.contains("mpeg") || name.endsWith(".mp3", true) -> ".mp3"
            sourceMime.contains("wav") || name.endsWith(".wav", true) -> ".wav"
            else -> error("MiMo 克隆音色仅支持 MP3 或 WAV 参考音频")
        }
        val mimeType = if (extension == ".mp3") "audio/mpeg" else "audio/wav"
        val input = requireNotNull(resolver.openInputStream(uri)) { "无法读取所选音频" }
        val bytes = input.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                total += count
                require(total <= MAX_SAMPLE_BYTES) { "参考音频过大，Base64 编码后必须小于 10 MB" }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        require(bytes.isNotEmpty()) { "参考音频为空" }
        if (!directory.isDirectory) check(directory.mkdirs() || directory.isDirectory)
        val ref = UUID.randomUUID().toString() + extension
        val target = fileFor(ref)
        target.writeBytes(bytes)
        return sample(ref, name.ifBlank { "voice-sample$extension" }, mimeType)
    }

    fun storeArchive(uri: Uri): List<MimoVoiceSample> {
        val input = requireNotNull(resolver.openInputStream(uri)) { "无法读取音色压缩包" }
        val result = mutableListOf<MimoVoiceSample>()
        var totalBytes = 0L
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) {
                    zip.closeEntry()
                    continue
                }
                val name = entry.name.substringAfterLast('/').trim()
                val extension = when {
                    name.endsWith(".mp3", true) -> ".mp3"
                    name.endsWith(".wav", true) -> ".wav"
                    else -> null
                }
                if (extension != null) {
                    val bytes = zip.readBounded(MAX_SAMPLE_BYTES)
                    totalBytes += bytes.size
                    require(totalBytes <= MAX_ARCHIVE_BYTES) { "音色压缩包过大" }
                    if (bytes.isNotEmpty()) {
                        if (!directory.isDirectory) check(directory.mkdirs() || directory.isDirectory)
                        val ref = UUID.randomUUID().toString() + extension
                        fileFor(ref).writeBytes(bytes)
                        result += sample(ref, name, if (extension == ".mp3") "audio/mpeg" else "audio/wav")
                    }
                }
                zip.closeEntry()
                require(result.size <= MAX_ARCHIVE_ENTRIES) { "音色压缩包中的音频数量过多" }
            }
        }
        require(result.isNotEmpty()) { "压缩包中没有找到 MP3/WAV 音色文件" }
        return result
    }

    fun storeDirectory(uri: Uri): List<MimoVoiceSample> {
        val root = DocumentFile.fromTreeUri(appContext, uri)
            ?: error("无法打开音色文件夹")
        val result = mutableListOf<MimoVoiceSample>()
        var totalBytes = 0L
        fun visit(directory: DocumentFile) {
            directory.listFiles().forEach { entry ->
                if (entry.isDirectory) {
                    visit(entry)
                    return@forEach
                }
                val name = entry.name.orEmpty()
                val extension = when {
                    name.endsWith(".mp3", true) -> ".mp3"
                    name.endsWith(".wav", true) -> ".wav"
                    else -> null
                } ?: return@forEach
                val bytes = requireNotNull(resolver.openInputStream(entry.uri)).use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var countTotal = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        countTotal += count
                        require(countTotal <= MAX_SAMPLE_BYTES) { "音色样本过大，单个文件不得超过 7.5 MB" }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                totalBytes += bytes.size
                require(totalBytes <= MAX_ARCHIVE_BYTES) { "音色文件夹总大小超过 300 MB" }
                if (!this@MimoVoiceSampleStore.directory.isDirectory) check(this@MimoVoiceSampleStore.directory.mkdirs() || this@MimoVoiceSampleStore.directory.isDirectory)
                val ref = UUID.randomUUID().toString() + extension
                fileFor(ref).writeBytes(bytes)
                result += sample(ref, name, if (extension == ".mp3") "audio/mpeg" else "audio/wav")
            }
        }
        visit(root)
        require(result.isNotEmpty()) { "文件夹中没有找到 WAV/MP3 音色文件" }
        return result
    }

    fun read(ref: String): ByteArray? = fileForOrNull(ref)?.takeIf(File::isFile)?.readBytes()

    fun metadataForSampleName(name: String): MimoVoiceMetadata? {
        val stem = name.substringBeforeLast('.')
        val entry = catalog[stem] ?: catalog[name] ?: return null
        return MimoVoiceMetadata(entry.name, entry.gender, entry.age, entry.trait, entry.scene)
    }

    fun delete(ref: String) {
        fileForOrNull(ref)?.delete()
    }

    fun prune(referencedRefs: Set<String>) {
        if (!directory.isDirectory) return
        directory.listFiles().orEmpty().forEach { file ->
            if (file.name !in referencedRefs) file.delete()
        }
    }

    private fun displayName(uri: Uri): String = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
        }.orEmpty()
    }.getOrDefault("")

    private fun sample(ref: String, fileName: String, mimeType: String): MimoVoiceSample {
        val stem = fileName.substringBeforeLast('.')
        val metadata = catalog[stem] ?: catalog[fileName]
        return MimoVoiceSample(
            ref = ref,
            name = metadata?.name ?: stem.ifBlank { fileName },
            mimeType = mimeType,
            gender = metadata?.gender.orEmpty(),
            age = metadata?.age.orEmpty(),
            trait = metadata?.trait.orEmpty(),
            scene = metadata?.scene.orEmpty(),
        )
    }

    private fun loadCatalog(): Map<String, MimoVoiceCatalogEntry> = runCatching {
        val root = org.json.JSONArray(
            appContext.assets.open("mimo-voice-catalog/qwen-audio-3.0-tts-plus.json")
                .bufferedReader().use { it.readText() }
        )
        buildMap {
            for (index in 0 until root.length()) {
                val item = root.optJSONObject(index) ?: continue
                val file = item.optString("file").trim()
                val stem = file.substringBeforeLast('.')
                val entry = MimoVoiceCatalogEntry(
                    name = item.optString("name"),
                    gender = item.optString("gender"),
                    age = item.optString("age"),
                    trait = item.optString("trait"),
                    scene = item.optString("scene"),
                )
                if (stem.isNotBlank()) put(stem, entry)
                if (file.isNotBlank()) put(file, entry)
            }
        }
    }.getOrDefault(emptyMap())

    private fun fileFor(ref: String): File = requireNotNull(fileForOrNull(ref)) { "无效的 MiMo 音色样本引用" }

    private fun fileForOrNull(ref: String): File? {
        if (!SAMPLE_REF.matches(ref)) return null
        return File(directory, ref)
    }

    private companion object {
        // MiMo limits the Base64 data URL to 10 MB, so reserve room for Base64's 4/3 expansion.
        const val MAX_SAMPLE_BYTES = 7_500_000
        const val MAX_ARCHIVE_BYTES = 300L * 1024L * 1024L
        const val MAX_ARCHIVE_ENTRIES = 500
        val SAMPLE_REF = Regex("[0-9a-fA-F-]{36}\\.(mp3|wav)")
    }

    private fun ZipInputStream.readBounded(maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            total += count
            require(total <= maxBytes) { "音色样本过大，单个文件不得超过 7.5 MB" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

}

private data class MimoVoiceCatalogEntry(
    val name: String,
    val gender: String,
    val age: String,
    val trait: String,
    val scene: String,
)
