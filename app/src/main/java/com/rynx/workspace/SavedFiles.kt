package com.rynx.workspace

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File

/**
 * Files the app writes itself (pictures, blob: and data: files), which Android's DownloadManager
 * does not know about. One small file per entry, so hubs in separate processes cannot
 * overwrite each other's records.
 */
internal object SavedFiles {
    /** [path] is only set below Android 10, where the file itself has to be deleted too. */
    class Entry(
        val key: String, val name: String, val uri: Uri, val type: String,
        val size: Long, val time: Long, val path: String?
    )

    private fun folder(context: Context) = File(context.filesDir, "saved").apply { mkdirs() }

    fun add(context: Context, uri: Uri, type: String, name: String, path: String? = null) {
        runCatching {
            // Android may have renamed the file to avoid a clash, so ask for the real name.
            var shown = name
            var size = path?.let { File(it).length() } ?: 0L
            context.contentResolver.query(uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) {
                    shown = it.getString(0) ?: shown
                    size = it.getLong(1).takeIf { bytes -> bytes > 0 } ?: size
                }
            }
            val json = JSONObject().put("name", shown).put("uri", uri.toString()).put("type", type)
                .put("size", size).put("time", System.currentTimeMillis())
            path?.let { json.put("path", it) }
            val key = "${System.currentTimeMillis()}-${System.nanoTime()}"
            val temp = File(folder(context), "$key.tmp")
            temp.writeText(json.toString())
            temp.renameTo(File(folder(context), "$key.json"))
        }
    }

    fun list(context: Context): List<Entry> =
        folder(context).listFiles().orEmpty().filter { it.name.endsWith(".json") }.mapNotNull { file ->
            runCatching {
                val o = JSONObject(file.readText())
                Entry(
                    file.name, o.getString("name"), Uri.parse(o.getString("uri")), o.getString("type"),
                    o.optLong("size"), o.optLong("time"), o.optString("path").ifEmpty { null }
                )
            }.getOrNull()
        }

    /** Deletes the file and its record. False when Android would not let the file go. */
    fun delete(context: Context, entry: Entry): Boolean {
        val gone = runCatching {
            entry.path?.let { File(it) }?.let { check(!it.exists() || it.delete()) }
            context.contentResolver.delete(entry.uri, null, null)
        }.isSuccess
        if (gone) File(folder(context), entry.key).delete()
        return gone
    }
}
