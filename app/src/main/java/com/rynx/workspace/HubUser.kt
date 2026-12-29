package com.rynx.workspace

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebView
import java.io.File

/** Remembers only a masked Google username per hub (first 5 letters + **), never the full email. */
internal object HubUser {
    private fun file(context: Context, id: Int) = File(context.filesDir, "user_$id")

    fun read(context: Context, id: Int) = runCatching { file(context, id).readText() }.getOrDefault("")

    fun clear(context: Context, id: Int) {
        file(context, id).delete()
    }

    private var pending: String? = null

    /** Sign out: also drop a name seen but not yet saved, so the next account does not get it. */
    fun forget(context: Context, id: Int) {
        pending = null
        clear(context, id)
    }

    private const val FIND = """(function(){
        var re=/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/;
        var a=document.querySelector('[aria-label*="Google Account"]');
        var m=a&&a.getAttribute('aria-label').match(re);
        if(m)return '!'+m[0].split('@')[0].slice(0,5);
        var e=document.querySelector('[data-email],#profileIdentifier,#identifierId');
        if(!e)return '';
        var t=e.getAttribute('data-email')||e.value||e.textContent||'';
        m=t.match(re);
        return m?m[0].split('@')[0].slice(0,5):'';
    })()"""

    private fun signedIn() = CookieManager.getInstance().getCookie("https://www.google.com")
        ?.split(";")?.any { it.trim().startsWith("SID=") } == true

    private fun save(context: Context, id: Int) {
        // Signed out on the website: drop the old name.
        if (!signedIn()) return clear(context, id)
        val name = pending ?: return
        if (read(context, id) != "$name**") file(context, id).writeText("$name**")
    }

    fun detect(view: WebView, id: Int) {
        if (id == 0) return
        val context = view.context.applicationContext
        save(context, id)
        view.postDelayed({
            val url = Uri.parse(view.url ?: return@postDelayed)
            val host = url.host.orEmpty()
            val google = url.scheme == "https" && (host == "google.com" || host.endsWith(".google.com") ||
                host == "google.co.in" || host.endsWith(".google.co.in"))
            if (!google) return@postDelayed
            view.evaluateJavascript(FIND) { result ->
                val found = result.trim('"')
                val sure = found.startsWith("!")
                val name = found.removePrefix("!")
                // Only the sign-in page or the account button may name the user.
                if (name.isNotEmpty() && name != "null" && (sure || (host == "accounts.google.com" && read(context, id).isEmpty()))) pending = name
                save(context, id)
            }
        }, 1200)
    }
}
