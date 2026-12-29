package com.rynx.workspace

import android.content.Context
import android.content.RestrictionsManager
import android.os.Bundle
import org.json.JSONArray

/**
 * Managed configuration (Android Enterprise app restrictions), with the same keys and values Chrome uses.
 * Only a device owner or profile owner can write it, so it cannot be changed from inside this app.
 */
internal object Managed {
    fun load(context: Context): UrlPolicy {
        val bundle = context.getSystemService(RestrictionsManager::class.java)?.applicationRestrictions
            ?: return UrlPolicy()
        return UrlPolicy(
            // The second key is the one Android System WebView and LineageOS Jelly use.
            list(bundle, "URLBlocklist") + list(bundle, "com.android.browser:URLBlocklist"),
            list(bundle, "URLAllowlist") + list(bundle, "com.android.browser:URLAllowlist"),
            bundle.getBoolean("ForceGoogleSafeSearch", false),
            bundle.getInt("IncognitoModeAvailability", 0) == 1
        )
    }

    /** Chrome takes a JSON array in a string. A plain string array is accepted too. */
    private fun list(bundle: Bundle, key: String): List<String> {
        bundle.getStringArray(key)?.let { return it.toList() }
        val text = bundle.getString(key) ?: return emptyList()
        return runCatching {
            val array = JSONArray(text)
            List(array.length()) { array.getString(it) }
        }.getOrDefault(emptyList())
    }
}
