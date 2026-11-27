package com.wordalarm.speech

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

/** The two speech models this slice supports. Each needs a fixed set of files. */
enum class ModelKind(val label: String, val dirName: String, val files: List<String>) {
    PARAKEET(
        label = "Parakeet TDT 0.6B v2 (int8)",
        dirName = "parakeet-tdt-0.6b-v2-int8",
        files = listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"),
    ),
    WHISPER(
        label = "Whisper base.en (int8)",
        dirName = "whisper-base.en",
        files = listOf("base.en-encoder.int8.onnx", "base.en-decoder.int8.onnx", "base.en-tokens.txt"),
    ),
}

/** Model files live in app-private storage: filesDir/models/<model>/<file>. */
class ModelStore(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "models")

    fun dir(kind: ModelKind) = File(root, kind.dirName)

    fun file(kind: ModelKind, name: String) = File(dir(kind), name)

    fun has(kind: ModelKind, name: String) = file(kind, name).let { it.isFile && it.length() > 0 }

    fun isComplete(kind: ModelKind) = kind.files.all { has(kind, it) }

    fun completeModels(): List<ModelKind> = ModelKind.entries.filter { isComplete(it) }

    /** The model the alarm should use, or null if none is fully imported. */
    fun preferred(preferWhisper: Boolean): ModelKind? {
        val order = if (preferWhisper) listOf(ModelKind.WHISPER, ModelKind.PARAKEET)
        else listOf(ModelKind.PARAKEET, ModelKind.WHISPER)
        return order.firstOrNull { isComplete(it) }
    }

    fun displayName(uri: Uri): String? =
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    fun size(uri: Uri): Long? =
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
        }

    /**
     * Copies the picked document into the model folder under [name].
     * Writes to a temp file first so a half-copied model is never used.
     */
    fun import(uri: Uri, kind: ModelKind, name: String, onProgress: (copied: Long, total: Long?) -> Unit) {
        val total = size(uri)
        val target = file(kind, name)
        target.parentFile?.mkdirs()
        val tmp = File(target.path + ".part")
        val input = appContext.contentResolver.openInputStream(uri)
            ?: error("Could not open the selected file")
        input.use { inp ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(1 shl 20)
                var copied = 0L
                var lastReport = 0L
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    copied += n
                    if (copied - lastReport >= (8 shl 20)) {
                        onProgress(copied, total)
                        lastReport = copied
                    }
                }
                onProgress(copied, total)
            }
        }
        if (total != null && tmp.length() != total) {
            tmp.delete()
            error("Copy incomplete: ${tmp.length()} of $total bytes")
        }
        target.delete()
        if (!tmp.renameTo(target)) error("Could not move the file into place")
    }

    fun delete(kind: ModelKind) {
        dir(kind).deleteRecursively()
    }
}
