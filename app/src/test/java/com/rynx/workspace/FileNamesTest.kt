package com.rynx.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamesTest {
    private val types = mapOf("image/png" to "png", "application/octet-stream" to "bin")

    private fun pick(url: String, header: String? = null, mime: String? = "application/octet-stream", link: String? = null) =
        FileNames.pick(url, header, mime, "download-1", link) { types[it] }

    @Test fun headerNameWins() =
        assertEquals("my app.apk", pick("https://x.com/get?id=1", "attachment; filename=\"my app.apk\""))

    @Test fun genericTypeKeepsTheExtension() = assertEquals("rynx.zip", pick("https://x.com/f/rynx.zip"))

    @Test fun encodedNameIsDecoded() = assertEquals(
        "r\u00e9sum\u00e9 final.pdf",
        pick("https://x.com/d", "attachment; filename=\"a.txt\"; filename*=UTF-8''r%C3%A9sum%C3%A9%20final.pdf")
    )

    @Test fun signedLinkNameIsRead() = assertEquals(
        "tool.apk",
        pick("https://h.com/abc123?response-content-disposition=attachment%3B%20filename%3Dtool.apk&x=1")
    )

    @Test fun missingExtensionComesFromTheType() =
        assertEquals("photo.png", pick("https://x.com/photo", mime = "image/png"))

    @Test fun unknownTypeAddsNoBin() = assertEquals("download-1", pick("blob:https://x.com/1234"))

    @Test fun longNamesFitTheFileSystem() {
        val name = pick("blob:https://x.com/1", link = "\u0905".repeat(150) + ".pdf")
        assertTrue(name.toByteArray().size <= 200 && name.endsWith(".pdf"))
    }

    @Test fun linkNameIsMadeSafe() = assertEquals("_a_b.txt", pick("blob:https://x.com/1", link = "../a:b.txt"))
}
