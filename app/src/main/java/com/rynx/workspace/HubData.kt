package com.rynx.workspace

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import java.io.File

/**
 * Erases a hub's data from the home screen without opening anything, so the screen never flashes.
 * The hub's process is stopped first, then its own WebView folders are changed on disk.
 */
internal object HubData {
    fun clearCache(context: Context, id: Int) {
        stop(context, id)
        cacheDir(context, id).deleteRecursively()
    }

    fun clearCookies(context: Context, id: Int) {
        stop(context, id)
        HubUser.clear(context, id)
        webDir(context, id).walkBottomUp()
            .filter { it.isFile && it.name.startsWith("Cookies") }
            .forEach { it.delete() }
    }

    /** Logins, site data, cache and open tabs. Shortcuts stay. */
    fun clearAll(context: Context, id: Int) {
        stop(context, id)
        webDir(context, id).deleteRecursively()
        cacheDir(context, id).deleteRecursively()
        File(context.filesDir, "last_$id").delete()
        Library.clear(context, Library.history(id))
        Settings(context).removePrefix(SiteRules.permissionPrefix(id))
        HubUser.clear(context, id)
        // The hub drops its saved tabs when it next opens: only its own process edits its preferences.
        resetMarker(context, id).writeText("")
    }

    /** Everything, shortcuts included. */
    fun remove(context: Context, id: Int) {
        clearAll(context, id)
        context.deleteSharedPreferences("workspace_$id")
        resetMarker(context, id).delete()
    }

    fun resetMarker(context: Context, id: Int) = File(context.filesDir, "reset_$id")

    private fun webDir(context: Context, id: Int) = File(context.dataDir, "app_webview_workspace$id")

    private fun cacheDir(context: Context, id: Int) = File(context.cacheDir, "WebView_workspace$id")

    private fun stop(context: Context, id: Int) {
        val name = "${context.packageName}:workspace$id"
        context.getSystemService(ActivityManager::class.java).runningAppProcesses
            ?.filter { it.processName == name }
            ?.forEach { Process.killProcess(it.pid) }
    }
}
