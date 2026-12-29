package com.rynx.workspace

import android.app.Application
import android.webkit.WebView

class RynxApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // WebView requires a unique data directory per process. Each workspace
        // Activity has its own :workspaceN process declared in AndroidManifest.xml.
        val processName = Application.getProcessName()
        val suffix = processName.substringAfterLast(':', "")
        if (suffix.matches(Regex("workspace([1-9]|1[0-9]|20)|incognito"))) {
            WebView.setDataDirectorySuffix(suffix)
        }
    }
}
