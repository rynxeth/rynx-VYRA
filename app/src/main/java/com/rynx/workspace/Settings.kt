package com.rynx.workspace

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class Script(val name: String, val site: String, val code: String, val on: Boolean)

/**
 * App settings in one small file, read fresh each time. SharedPreferences is cached per
 * process, so hubs would not see changes made on the home screen.
 */
internal class Settings(context: Context) {
    private val file = File(context.filesDir, "settings.json")

    private fun read() = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())

    private fun edit(change: (JSONObject) -> Unit) = FileGuard.locked(file) {
        val json = read()
        change(json)
        val temp = File(file.path + ".tmp")
        temp.writeText(json.toString())
        temp.renameTo(file)
        Unit
    }

    fun string(key: String, fallback: String): String = read().optString(key, fallback)
    fun flag(key: String, fallback: Boolean): Boolean = read().optBoolean(key, fallback)
    fun number(key: String, fallback: Int): Int = read().optInt(key, fallback)
    fun put(key: String, value: Any) = edit { it.put(key, value) }
    /** A saved yes or no, or null when the person has not chosen. */
    fun choice(key: String): Boolean? = read().let { if (it.has(key)) it.optBoolean(key) else null }
    fun remove(key: String) = edit { it.remove(key) }
    fun removePrefix(prefix: String) = edit { json ->
        json.keys().asSequence().filter { it.startsWith(prefix) }.toList().forEach { json.remove(it) }
    }
    fun count(prefix: String) = read().keys().asSequence().count { it.startsWith(prefix) }

    fun scripts(): List<Script> {
        val array = read().optJSONArray("scripts") ?: return emptyList()
        return List(array.length()) {
            val o = array.getJSONObject(it)
            Script(o.optString("n"), o.optString("s"), o.optString("c"), o.optBoolean("on", true))
        }
    }

    fun saveScripts(list: List<Script>) = edit { json ->
        val array = JSONArray()
        list.forEach {
            array.put(JSONObject().put("n", it.name).put("s", it.site).put("c", it.code).put("on", it.on))
        }
        json.put("scripts", array)
    }

    fun searchPrefix(): String = SEARCH_ENGINES[string(SEARCH, "Google")] ?: SEARCH_ENGINES.getValue("Google")

    companion object {
        const val TOOLBAR = "toolbar"
        const val SORT = "sort"
        const val SEARCH = "search"
        const val SUGGEST = "suggest"
        const val TRACKING = "tracking"
        const val OPEN_DOWNLOADS = "open_downloads"
        const val HUB_COUNT = "hub_count"
        const val MAX_HUBS = 20

        val SEARCH_ENGINES = linkedMapOf(
            "Google" to "https://www.google.com/search?q=",
            "DuckDuckGo" to "https://duckduckgo.com/?q=",
            "Bing" to "https://www.bing.com/search?q=",
            "Brave" to "https://search.brave.com/search?q="
        )
    }
}
