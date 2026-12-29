package com.rynx.workspace

/**
 * The rules of Chrome's managed policies URLBlocklist and URLAllowlist, plus ForceGoogleSafeSearch.
 * Pure Kotlin for unit tests.
 */
class UrlPolicy(
    blocked: List<String> = emptyList(),
    allowed: List<String> = emptyList(),
    val forceSafeSearch: Boolean = false,
    val incognitoOff: Boolean = false
) {
    private class Address(val scheme: String, val host: String, val port: Int, val path: String, val query: List<String>)

    private class Rule(
        val scheme: String?, val host: String, val exact: Boolean, val port: Int?,
        val path: String, val query: List<String>, val allow: Boolean
    ) {
        fun matches(a: Address) = (scheme == null || scheme == a.scheme) &&
            (host.isEmpty() || a.host == host || (!exact && a.host.endsWith(".$host"))) &&
            (port == null || port == a.port) && a.path.startsWith(path) && a.query.containsAll(query)
    }

    private val rules = blocked.mapNotNull { rule(it, false) } + allowed.mapNotNull { rule(it, true) }

    val blockedCount = blocked.size
    val hasRules get() = rules.isNotEmpty()

    /** The most specific matching rule decides; on a tie the allow rule wins, as in Chrome. */
    fun blocks(url: String): Boolean {
        val address = parse(url) ?: return false
        val best = rules.filter { it.matches(address) }.maxWithOrNull(
            compareBy<Rule>({ it.host.length }, { if (it.exact) 1 else 0 }, { it.path.length },
                { it.query.size }, { if (it.allow) 1 else 0 })
        )
        return best != null && !best.allow
    }

    /** Adds safe=active to Google searches when SafeSearch is forced. */
    fun safeSearch(url: String): String {
        if (!forceSafeSearch) return url
        val address = parse(url) ?: return url
        if (!GOOGLE.matches(address.host) || (address.path != "/search" && address.path != "/images")) return url
        if (address.query.lastOrNull { it.startsWith("safe=") } == "safe=active") return url
        val base = url.substringBefore('#')
        val kept = base.substringAfter('?', "").split('&').filter { it.isNotEmpty() && !it.startsWith("safe=") }
        val fragment = if ('#' in url) "#" + url.substringAfter('#') else ""
        return base.substringBefore('?') + "?" + (kept + "safe=active").joinToString("&") + fragment
    }

    private fun parse(url: String): Address? {
        val scheme = url.substringBefore("://", "").lowercase()
        if (scheme != "https" && scheme != "http") return null
        val rest = url.substringAfter("://").substringBefore('#')
        val end = rest.indexOfFirst { it == '/' || it == '?' || it == '\\' }.let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, end).substringAfterLast('@')
        val host = authority.substringBefore(':').lowercase().trimEnd('.')
        val port = authority.substringAfter(':', "").toIntOrNull() ?: if (scheme == "https") 443 else 80
        val tail = rest.substring(end)
        return Address(
            scheme, host, port, tail.substringBefore('?').ifEmpty { "/" },
            tail.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
        )
    }

    private fun rule(text: String, allow: Boolean): Rule? {
        var value = text.trim()
        if (value.isEmpty()) return null
        var scheme: String? = null
        if ("://" in value) {
            scheme = value.substringBefore("://").lowercase().takeIf { it != "*" }
            value = value.substringAfter("://")
        }
        val end = value.indexOfFirst { it == '/' || it == '?' }.let { if (it < 0) value.length else it }
        var host = value.substring(0, end).substringAfterLast('@').lowercase()
        val port = host.substringAfter(':', "").toIntOrNull()
        host = host.substringBefore(':').trimEnd('.')
        if (host == "*") host = ""
        val exact = host.startsWith(".")
        val tail = value.substring(end)
        return Rule(
            scheme, host.removePrefix("."), exact, port, tail.substringBefore('?'),
            tail.substringAfter('?', "").split('&').filter { it.isNotEmpty() && it != "*" }, allow
        )
    }

    private companion object {
        val GOOGLE = Regex("^(www\\.)?google\\.[a-z]{2,3}(\\.[a-z]{2})?$")
    }
}
