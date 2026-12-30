package io.legado.app.help.readaloud.playback

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream
import java.io.BufferedInputStream

data class MimoVoiceSample(
    val ref: String,
    val name: String,
    val mimeType: String,
)

/** Keeps clone references private to the app; only a bounded sample is loaded for each request. */
class MimoVoiceSampleStore(context: Context) {
    private val resolver = context.applicationContext.contentResolver
    private val directory = File(context.applicationContext.filesDir, "mimo-tts-voice-samples")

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
        return MimoVoiceSample(ref, name.ifBlank { "voice-sample$extension" }, mimeType)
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
                        result += MimoVoiceSample(
                            ref = ref,
                            name = name.substringBeforeLast('.').ifBlank { name },
                            mimeType = if (extension == ".mp3") "audio/mpeg" else "audio/wav",
                        )
                    }
                }
                zip.closeEntry()
                require(result.size <= MAX_ARCHIVE_ENTRIES) { "音色压缩包中的音频数量过多" }
            }
        }
        require(result.isNotEmpty()) { "压缩包中没有找到 MP3/WAV 音色文件" }
        return result
    }

    fun read(ref: String): ByteArray? = fileForOrNull(ref)?.takeIf(File::isFile)?.readBytes()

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

    private fun fileFor(ref: String): File = requireNotNull(fileForOrNull(ref)) { "无效的 MiMo 音色样本引用" }

    private fun fileForOrNull(ref: String): File? {
        if (!SAMPLE_REF.matches(ref)) return null
        return File(directory, ref)
    }

    private companion object {
        // MiMo limits the Base64 data URL to 10 MB, so reserve room for Base64's 4/3 expansion.
        const val MAX_SAMPLE_BYTES = 7_500_000
        const val MAX_ARCHIVE_BYTES = 256L * 1024L * 1024L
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
