package com.rynx.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserUrlTest {
    @Test fun keepsTypedHttp() {
        assertEquals("http://example.com/path", BrowserUrl.fromAddressBar("http://example.com/path"))
    }

    @Test fun opensIpAndLocalNamesOverHttp() {
        assertEquals("http://192.168.0.14:8787", BrowserUrl.fromAddressBar("192.168.14:8787"))
        assertEquals("http://8.8.8.8", BrowserUrl.fromAddressBar("8.8.8.8"))
        assertEquals("http://nas:5000", BrowserUrl.fromAddressBar("nas:5000"))
        assertEquals("http://router.lan/admin", BrowserUrl.fromAddressBar("router.lan/admin"))
        assertEquals("http://localhost", BrowserUrl.fromAddressBar("localhost"))
        assertEquals("http://[::1]:8080", BrowserUrl.fromAddressBar("[::1]:8080"))
    }

    @Test fun slashedWordsStaySearches() {
        listOf("and/or", "AC/DC", "w/o").forEach {
            assertEquals(true, BrowserUrl.fromAddressBar(it)!!.startsWith("https://www.google.com/search?q="))
        }
        assertEquals("http://nas/", BrowserUrl.fromAddressBar("nas/"))
        assertEquals("http://localhost/app", BrowserUrl.fromAddressBar("localhost/app"))
    }

    @Test fun wordsAndNumbersStaySearches() {
        listOf("pizza", "2024").forEach {
            assertEquals("https://www.google.com/search?q=$it", BrowserUrl.fromAddressBar(it))
        }
    }

    @Test fun keepsHttpOnTheLocalNetwork() {
        assertEquals("http://192.168.1.4:8787/", BrowserUrl.fromAddressBar("http://192.168.1.4:8787/"))
        assertEquals("http://192.168.1.4:8787", BrowserUrl.fromAddressBar("192.168.1.4:8787"))
        assertEquals(false, BrowserUrl.isPublicHttp("http://localhost:5000"))
    }

    @Test fun treatsLookalikeAndPublicHostsAsPublic() {
        listOf("192.168.1.4.example.com", "192.168.1.4@example.com", "172.32.0.1", "8.8.8.8", "134744072").forEach {
            assertEquals(it, true, BrowserUrl.isPublicHttp("http://$it/"))
        }
    }

    @Test fun addsHttpsToDomain() {
        assertEquals("https://example.com", BrowserUrl.fromAddressBar("example.com"))
    }

    @Test fun acceptsHostWithPort() {
        assertEquals("https://example.com:8443/path", BrowserUrl.fromAddressBar("example.com:8443/path"))
    }

    @Test fun turnsWordsIntoSearch() {
        assertEquals(
            "https://www.google.com/search?q=hello%20world",
            BrowserUrl.fromAddressBar("hello world")
        )
    }

    @Test fun rejectsDangerousSchemes() {
        assertNull(BrowserUrl.fromAddressBar("javascript:alert(1)"))
        assertNull(BrowserUrl.fromAddressBar("file:///etc/passwd"))
        assertNull(BrowserUrl.fromAddressBar("intent://example.com"))
    }

    @Test fun rejectsEmptyInput() {
        assertNull(BrowserUrl.fromAddressBar("  "))
    }
}
