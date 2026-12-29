package com.rynx.workspace

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle

/**
 * Receives links and shared text from other apps. It has no screen: it passes the address into this
 * app's own task, above whatever is open, so an open hub is not closed.
 */
class LinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = intent.takeIf { it.action == Intent.ACTION_SEND }
            ?.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                Regex("https?://\\S+").find(text)?.value
                    ?: BrowserUrl.fromAddressBar(text, Settings(this).searchPrefix())
            }
        val url = (shared ?: intent.dataString)
            ?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
        startActivity(Intent(this, OpenLinkActivity::class.java)
            // Unique, or Android may only bring the task forward and drop the new link.
            .setData(Uri.parse("rynx-link:${System.nanoTime()}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(WorkspaceActivity.EXTRA_URL, url))
        finish()
    }
}
