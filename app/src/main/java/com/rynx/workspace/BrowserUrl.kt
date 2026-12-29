package com.rynx.workspace

import java.net.URLEncoder

/**
 * URL policy shared by the address bar and navigation interception.
 * Plain HTTP works the way it does in Chrome: freely on this device and the local network (see [isLocalHost]),
 * and on the public web only after HTTPS has failed and the person chose to continue.
 */
object BrowserUrl {
    fun fromAddressBar(raw: String, search: String = "https://www.google.com/search?q="): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null

        val lower = value.lowercase()
        if (lower.startsWith("javascript:") ||
            lower.startsWith("data:") ||
            lower.startsWith("file:") ||
            lower.startsWith("content:") ||
            lower.startsWith("intent:")) return null

        if (lower.startsWith("https://")) return value
        // A typed http:// is kept. The browser still tries HTTPS first for public sites.
        if (lower.startsWith("http://")) return "http://" + expandIpv4(value.substring(7), true)

        val address = if (value.contains(' ')) value else expandIpv4(value, false)
        val authority = address.takeWhile { it != '/' && it != '?' && it != '#' }
        val ipv4 = IPV4.matches(authority.substringBeforeLast(':')) || IPV4.matches(authority)
        val ipv6 = Regex("^\\[[0-9a-fA-F:.]+](:\\d+)?$").matches(authority)
        if (!value.contains(' ') && (ipv4 || ipv6 || isLocalHttp("http://$address"))) {
            // Words such as "pizza" or "and/or" stay searches. "nas/" and "nas:5000" are addresses.
            val word = authority.none { it == '.' || it == ':' } && address != "$authority/"
            if (!word || authority.equals("localhost", true)) return "http://$address"
        }

        val hostWithPort = Regex("^[A-Za-z0-9.-]+:\\d+(/.*)?$").matches(value)
        val hasExplicitScheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(value)
        if (hasExplicitScheme || (value.contains(':') && !hostWithPort && !value.contains(' '))) return null

        return if ((value.contains('.') || hostWithPort) && !value.contains(' ')) {
            "https://$value"
        } else {
            search + URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        }
    }

    private val IPV4 = Regex("((25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1?\\d?\\d)")

    /**
     * Writes out the short IPv4 form as Chrome reads it: 192.168.14:8787 means 192.168.0.14:8787.
     * Without http:// this needs a port, so a number such as 3.14 stays a search.
     */
    private fun expandIpv4(value: String, explicit: Boolean): String {
        val end = value.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) value.length else it }
        val authority = value.substring(0, end)
        val host = authority.substringBefore(':')
        if (!explicit && ':' !in authority) return value
        val parts = host.split('.')
        if (parts.size !in 2..3 || parts.any { !Regex("0|[1-9]\\d{0,4}").matches(it) }) return value
        val numbers = parts.map { it.toInt() }
        val last = numbers.last()
        val tailSize = 5 - numbers.size // how many bytes the last number fills
        if (numbers.dropLast(1).any { it > 255 } || last >= 1L shl (8 * tailSize)) return value
        val bytes = numbers.dropLast(1) + (tailSize - 1 downTo 0).map { (last shr (8 * it)) and 255 }
        return bytes.joinToString(".") + authority.substring(host.length) + value.substring(end)
    }

    /** True for a plain HTTP address out on the public internet. */
    fun isPublicHttp(url: String) = url.startsWith("http://", true) && !isLocalHttp(url)

    /** An http:// address that stays on this device or the local network. */
    fun isLocalHttp(url: String): Boolean {
        if (!url.startsWith("http://", true)) return false
        // Only the authority matters; a path with spaces or other odd characters must not change the answer.
        val authority = url.substring(7).takeWhile { it != '/' && it != '?' && it != '#' }
        val host = runCatching { java.net.URI("http://$authority").host }.getOrNull() ?: return false
        return isLocalHost(host)
    }

    private val LOCAL_SUFFIXES = listOf(".localhost", ".local", ".lan", ".internal", ".home.arpa")

    /** localhost, one-word and local names, and literal private, link-local, loopback or Tailscale (100.64/10) addresses. */
    private fun isLocalHost(raw: String): Boolean {
        val host = raw.lowercase().removeSurrounding("[", "]").trimEnd('.')
        if (host == "localhost" || LOCAL_SUFFIXES.any { host.endsWith(it) }) return true
        // A one-word name such as "nas" or "raspberrypi" can only be on the local network.
        if (Regex("[a-z][a-z0-9-]*").matches(host) && !host.startsWith("0x")) return true
        if (':' in host) return host == "::1" || Regex("^(f[cd][0-9a-f]{2}|fe[89ab][0-9a-f]):.*").matches(host)
        // Exactly four plain decimal parts: forms like 010.0.0.1 are read differently by different parsers.
        val parts = host.split('.')
        if (parts.size != 4 || parts.any { !Regex("0|[1-9][0-9]{0,2}").matches(it) || it.toInt() > 255 }) return false
        val a = parts[0].toInt()
        val c = parts[1].toInt()
        return a == 10 || a == 127 || (a == 192 && c == 168) || (a == 172 && c in 16..31) ||
            (a == 169 && c == 254) || (a == 100 && c in 64..127)
    }

    fun isExternalSafeScheme(scheme: String?): Boolean =
        scheme?.lowercase() in setOf("mailto", "tel", "sms", "geo")
}
