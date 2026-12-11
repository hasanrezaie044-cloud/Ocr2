package com.hasan.statementscan.ocr

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException

/**
 * Offline model files: det.onnx, rec.onnx, dict.txt.
 * Looked up first in filesDir/models (imported from Settings), then in assets/models.
 */
class ModelStore(private val context: Context) {
    data class Status(val present: Map<String, Boolean>) {
        val allPresent get() = present.values.all { it }
        val missing get() = present.filterValues { !it }.keys.toList()
    }

    private val dir: File get() = File(context.filesDir, "models").apply { mkdirs() }

    private fun assetExists(name: String): Boolean = try {
        context.assets.open("models/$name").close(); true
    } catch (e: IOException) { false }

    fun has(name: String) = File(dir, name).exists() || assetExists(name)

    fun status() = Status(ALL.associateWith { has(it) })

    fun readBytes(name: String): ByteArray {
        val f = File(dir, name)
        return if (f.exists()) f.readBytes() else context.assets.open("models/$name").use { it.readBytes() }
    }

    fun readText(name: String): String = String(readBytes(name), Charsets.UTF_8)

    fun import(uri: Uri, name: String) {
        val tmp = File(dir, "$name.tmp")
        context.contentResolver.openInputStream(uri)?.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            ?: throw IOException("cannot open $uri")
        val dst = File(dir, name)
        if (dst.exists()) dst.delete()
        tmp.renameTo(dst)
    }

    companion object {
        const val DET = "det.onnx"
        const val REC = "rec.onnx"
        const val DICT = "dict.txt"
        val ALL = listOf(DET, REC, DICT)
    }
}
