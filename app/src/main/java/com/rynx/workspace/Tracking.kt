package com.rynx.workspace

/** Removes well known tracking parameters from web addresses. Pure Kotlin for unit tests. */
object Tracking {
    private val exact = setOf(
        "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "twclid",
        "igshid", "mc_cid", "mc_eid", "_hsenc", "_hsmi", "mkt_tok", "vero_id"
    )

    fun strip(url: String): String {
        // Sign-in addresses are left exactly as the site built them.
        if (url.startsWith("https://accounts.google.com/")) return url
        val fragmentAt = url.indexOf('#')
        val fragment = if (fragmentAt >= 0) url.substring(fragmentAt) else ""
        val base = if (fragmentAt >= 0) url.substring(0, fragmentAt) else url
        val queryAt = base.indexOf('?')
        if (queryAt < 0) return url
        val parts = base.substring(queryAt + 1).split('&')
        val kept = parts.filterNot {
            val name = it.substringBefore('=').lowercase()
            name.startsWith("utm_") || name in exact
        }
        if (kept.size == parts.size) return url
        val query = if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
        return base.substring(0, queryAt) + query + fragment
    }
}
