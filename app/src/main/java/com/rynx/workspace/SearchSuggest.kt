package com.rynx.workspace

import java.net.URLEncoder

/** Where search suggestions come from, and what may be sent there. Pure Kotlin for unit tests. */
object SearchSuggest {
    private val endpoints = mapOf(
        "Google" to "https://suggestqueries.google.com/complete/search?client=firefox&ie=utf-8&oe=utf-8&q=",
        "DuckDuckGo" to "https://duckduckgo.com/ac/?type=list&q=",
        "Bing" to "https://api.bing.com/osjson.aspx?query=",
        "Brave" to "https://search.brave.com/api/suggest?q="
    )

    /** Null when [typed] is an address or too long: only search words ever leave the phone. */
    fun url(engine: String, typed: String, safe: Boolean = false): String? {
        val query = typed.trim()
        if (query.isEmpty() || query.length > 100 || '@' in query) return null
        if (BrowserUrl.fromAddressBar(query, MARK)?.startsWith(MARK) != true) return null
        val base = endpoints[engine] ?: endpoints.getValue("Google")
        return base + URLEncoder.encode(query, "UTF-8") + if (safe) "&safe=active" else ""
    }

    private const val MARK = "search:"
}
