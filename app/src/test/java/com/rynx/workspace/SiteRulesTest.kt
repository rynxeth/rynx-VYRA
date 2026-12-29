package com.rynx.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteRulesTest {
    @Test fun permissionsAreSavedPerOrigin() {
        val key = SiteRules.permissionKey(2, "https://Example.com/a?b=1", "camera")
        assertEquals("perm|2|https://example.com|camera", key)
        assertEquals(key, SiteRules.permissionKey(2, "https://example.com/", "camera"))
        assertNotEquals(key, SiteRules.permissionKey(2, "http://example.com/", "camera"))
        assertNotEquals(key, SiteRules.permissionKey(2, "https://example.com:8443/", "camera"))
        assertFalse(SiteRules.permissionKey(12, "https://a.com", "camera").startsWith(SiteRules.permissionPrefix(1)))
    }

    @Test fun onlyRealLinksOpenAsTabs() {
        assertTrue(SiteRules.opensAsTab("https://other.com/x", "https://site.com/"))
        assertFalse(SiteRules.opensAsTab("https://site.com/login#", "https://site.com/login"))
        assertFalse(SiteRules.opensAsTab("javascript:void(0)", "https://site.com/"))
    }

    @Test fun scriptSiteAcceptsAFullAddress() {
        assertEquals("youtube.com", SiteRules.scriptSite("https://www.YouTube.com/feed"))
        assertEquals("youtube.com", SiteRules.scriptSite("*.youtube.com"))
        assertEquals("*", SiteRules.scriptSite("*"))
    }
}
