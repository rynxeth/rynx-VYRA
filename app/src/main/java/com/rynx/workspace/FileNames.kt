package com.rynx.workspace

import java.net.URLDecoder

/**
 * The name a download is saved under. Android's URLUtil.guessFileName swaps the real extension for
 * ".bin" when a server says application/octet-stream, so the name is worked out here instead.
 */
internal object FileNames {
    private val extension = Regex("\\.(?=[A-Za-z0-9]*[A-Za-z])[A-Za-z0-9]{1,8}$")
    private val encodedName = Regex("(?i)filename\\*\\s*=\\s*([^';]*)'[^';]*'([^;]+)")
    private val plainName = Regex("(?i)filename\\s*=\\s*(?:\"([^\"]*)\"|([^;]+))")
    private val illegal = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    private val scripts = setOf(".php", ".asp", ".aspx", ".jsp", ".cgi")
    private const val GENERIC = "application/octet-stream"
    private const val MAX_BYTES = 200 // Android allows 255 bytes, and Hindi letters take 3 each

    /**
     * [suggested] is the name the page gave its link. [extensionOf] maps a MIME type to an extension.
     * An extension the name already has is never replaced.
     */
    fun pick(
        url: String,
        disposition: String?,
        mime: String?,
        fallback: String,
        suggested: String? = null,
        extensionOf: (String) -> String?
    ): String {
        val given = clean(suggested) ?: clean(fromHeader(disposition)) ?: clean(fromQuery(url))
        var name = given ?: clean(fromPath(url)) ?: fallback
        val wanted = mime?.takeIf { it.isNotEmpty() && it != GENERIC }?.let(extensionOf)
        val current = extension.find(name)?.value
        if (current == null) {
            if (wanted != null) name = "$name.$wanted"
        } else if (given == null && current.lowercase() in scripts && wanted != null && wanted != "html") {
            name = name.dropLast(current.length) + ".$wanted" // download.php is not the file's real name
        }
        return shorten(name)
    }

    private fun decode(value: String, charset: String = "UTF-8") =
        runCatching { URLDecoder.decode(value.replace("+", "%2B"), charset) }.getOrDefault(value)

    private fun fromHeader(header: String?): String? {
        if (header == null) return null
        encodedName.find(header)?.let {
            return decode(it.groupValues[2].trim().trim('"'), it.groupValues[1].ifEmpty { "UTF-8" })
        }
        val match = plainName.find(header) ?: return null
        return match.groupValues[1].ifEmpty { match.groupValues[2].trim() }
    }

    /** Signed storage links carry the name in the query. */
    private fun fromQuery(url: String): String? {
        if (!url.startsWith("http", true)) return null
        val query = url.substringBefore('#').substringAfter('?', "").split('&')
            .associate { it.substringBefore('=').lowercase() to decode(it.substringAfter('=', "")) }
        return fromHeader(query["response-content-disposition"]) ?: query["filename"] ?: query["file_name"]
    }

    private fun fromPath(url: String): String? {
        if (!url.startsWith("http", true)) return null
        val path = url.substringBefore('#').substringBefore('?').substringAfter("://")
        return if ('/' in path) decode(path.substringAfterLast('/')) else null
    }

    private fun clean(name: String?): String? =
        name?.replace(illegal, "_")?.trim()?.trimStart('.')?.ifEmpty { null }

    private fun shorten(name: String): String {
        val end = extension.find(name)?.value.orEmpty()
        var stem = name.dropLast(end.length)
        while (stem.isNotEmpty() && (stem + end).toByteArray().size > MAX_BYTES)
            stem = stem.dropLast(if (stem.last().isLowSurrogate()) 2 else 1) // never half an emoji
        return stem + end
    }
}
