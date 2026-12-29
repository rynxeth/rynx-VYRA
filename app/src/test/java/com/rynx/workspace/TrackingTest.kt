package com.rynx.workspace

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackingTest {
    @Test
    fun removesTrackingAndKeepsTheRest() {
        assertEquals(
            "https://a.com/p?id=7#top",
            Tracking.strip("https://a.com/p?utm_source=x&id=7&fbclid=abc#top")
        )
        assertEquals("https://a.com/p", Tracking.strip("https://a.com/p?gclid=1"))
        assertEquals("https://a.com/?q=a%20b", Tracking.strip("https://a.com/?q=a%20b"))
    }
}
