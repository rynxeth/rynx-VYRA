package com.rynx.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchSuggestTest {
    @Test fun wordsAreSentToTheChosenEngine() {
        assertEquals("https://duckduckgo.com/ac/?type=list&q=red+shoes", SearchSuggest.url("DuckDuckGo", " red shoes "))
        assertTrue(SearchSuggest.url("Google", "cats", safe = true)!!.endsWith("q=cats&safe=active"))
    }

    @Test fun addressesAreNeverSent() {
        listOf("example.com", "https://a.com/?token=1", "192.168.1.1", "localhost", "nas:5000",
            "me@mail.com", "file:///x", "", "x".repeat(101)).forEach {
            assertNull(it, SearchSuggest.url("Google", it))
        }
    }
}
