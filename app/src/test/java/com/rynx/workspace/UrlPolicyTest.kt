package com.rynx.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlPolicyTest {
    @Test fun domainCoversSubdomainsOnly() {
        val p = UrlPolicy(listOf("youtube.com"))
        assertTrue(p.blocks("https://youtube.com/"))
        assertTrue(p.blocks("https://m.youtube.com/watch?v=1"))
        assertTrue(p.blocks("https://user@WWW.YouTube.com./"))
        assertFalse(p.blocks("https://notyoutube.com/"))
        assertFalse(p.blocks("https://example.com/?u=youtube.com"))
    }

    @Test fun allowlistAndPaths() {
        val p = UrlPolicy(listOf("*"), listOf("example.com/docs"))
        assertTrue(p.blocks("https://example.com/"))
        assertFalse(p.blocks("https://example.com/docs/a"))
        assertTrue(UrlPolicy(listOf(".example.com")).blocks("https://example.com/"))
        assertFalse(UrlPolicy(listOf(".example.com")).blocks("https://www.example.com/"))
    }

    @Test fun safeSearch() {
        val p = UrlPolicy(forceSafeSearch = true)
        assertEquals("https://www.google.com/search?q=a&safe=active", p.safeSearch("https://www.google.com/search?q=a&safe=off"))
        assertEquals("https://example.com/search?q=a", p.safeSearch("https://example.com/search?q=a"))
        val done = "https://www.google.co.in/search?q=a&safe=active"
        assertEquals(done, p.safeSearch(done))
    }
}
