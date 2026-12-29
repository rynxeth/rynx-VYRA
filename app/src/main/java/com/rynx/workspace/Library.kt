package com.rynx.workspace

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class Page(val title: String, val url: String)

/** Small page lists kept in files and read fresh, because every hub runs in its own process. */
internal object Library {
    const val BOOKMARKS = "bookmarks"
    fun history(hub: Int) = "history_$hub"

    fun read(c: Context, name: String): List<Page> = runCatching {
        val a = JSONArray(File(c.filesDir, "$name.json").readText())
        List(a.length()) { a.getJSONObject(it).let { o -> Page(o.getString("t"), o.getString("u")) } }
    }.getOrDefault(emptyList())

    private fun write(c: Context, name: String, pages: List<Page>) {
        runCatching {
            val a = JSONArray()
            pages.forEach { a.put(JSONObject().put("t", it.title).put("u", it.url)) }
            val temp = File(c.filesDir, "$name.tmp")
            temp.writeText(a.toString())
            temp.renameTo(File(c.filesDir, "$name.json"))
        }
    }

    /** Reading and writing happen under one lock, so two hubs cannot overwrite each other's change. */
    private fun change(c: Context, name: String, edit: () -> Unit) {
        runCatching { FileGuard.locked(File(c.filesDir, "$name.json"), edit) }
    }

    fun add(c: Context, name: String, page: Page) = change(c, name) {
        write(c, name, (listOf(page) + read(c, name).filter { it.url != page.url }).take(500))
    }
    fun remove(c: Context, name: String, url: String) =
        change(c, name) { write(c, name, read(c, name).filter { it.url != url }) }
    fun clear(c: Context, name: String) = change(c, name) { File(c.filesDir, "$name.json").delete() }
}
