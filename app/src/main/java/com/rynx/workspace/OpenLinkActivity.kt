package com.rynx.workspace

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Opens a hub shortcut, or asks which hub a link from outside should open in. */
class OpenLinkActivity : Activity() {
    private var chosen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Nothing of the app is open yet: put the home screen underneath first.
        if (isTaskRoot) {
            startActivities(arrayOf(Intent(this, HomeActivity::class.java), Intent(intent).setFlags(0)))
            finish()
            return
        }
        val settings = Settings(this)
        val url = intent.getStringExtra(WorkspaceActivity.EXTRA_URL)
        val hub = intent.getIntExtra(HomeActivity.EXTRA_HUB, -1)
        val ids = Hubs.active(settings)
        when {
            hub in ids -> open(hub, null)
            url != null -> sheet("Open link in", ids.map { id ->
                Action(R.drawable.ic_open, Hubs.name(this, id), hubColor(settings, id)) { open(id, url) }
            } + listOfNotNull(if (Managed.load(this).incognitoOff) null
                else Action(R.drawable.ic_incognito, "Incognito") { open(0, url) }),
                closed = { if (!chosen && !isDestroyed) finish() })
            else -> finish()
        }
    }

    private fun open(id: Int, url: String?) {
        chosen = true
        Hubs.open(this, id, url)
        finish()
    }

    override fun onDestroy() {
        dismissSheets()
        super.onDestroy()
    }
}
