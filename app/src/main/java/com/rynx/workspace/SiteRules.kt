package com.rynx.workspace

/** Small decisions about sites. Pure Kotlin for unit tests. */
object SiteRules {
    const val PERMISSION = "perm|"

    fun permissionPrefix(hub: Int) = "$PERMISSION$hub|"

    /** Saved per hub and per origin, so http and https or another port never share a choice. */
    fun permissionKey(hub: Int, url: String, kind: String): String {
        val scheme = url.substringBefore("://", "").lowercase()
        val authority = url.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }
            .substringAfterLast('@').lowercase()
        return "${permissionPrefix(hub)}$scheme://$authority|$kind"
    }

    /** What was typed as a script's site, as a host: "https://www.youtube.com/feed" means youtube.com. */
    fun scriptSite(typed: String): String = typed.trim().lowercase().substringAfter("://")
        .takeWhile { it != '/' && it != '?' && it != '#' && it != ':' }
        .removePrefix("*.").removePrefix("www.").ifEmpty { "*" }

    /** A tapped link gets its own tab. "#" and script links usually open a sign-in popup instead. */
    fun opensAsTab(link: String, page: String?): Boolean =
        (link.startsWith("https://", true) || link.startsWith("http://", true)) &&
            link.substringBefore('#') != page?.substringBefore('#')
}
