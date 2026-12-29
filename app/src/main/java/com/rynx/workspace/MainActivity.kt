package com.rynx.workspace

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Launcher entry only. HomeActivity is singleTask, so if the icon pointed straight at it,
 * tapping the icon would close the open hub. This keeps the old component name, so the
 * existing app icon and pinned hub shortcuts keep working.
 */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pinned = intent.hasExtra(HomeActivity.EXTRA_HUB)
        // Not the task root means the app is already open: just return to what was on screen.
        if (pinned) {
            // Goes on top of what is open, so a hub already in use keeps its pages.
            val open = Intent(this, OpenLinkActivity::class.java)
                .putExtra(HomeActivity.EXTRA_HUB, intent.getIntExtra(HomeActivity.EXTRA_HUB, -1))
            // Started by the shortcut itself: restart the task on the home screen. Otherwise Android
            // only brings the app forward for the next shortcut, and that hub does not open.
            if (isTaskRoot) startActivities(arrayOf(Intent(this, HomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK), open))
            else startActivity(open)
        } else if (isTaskRoot) {
            startActivity(Intent(this, HomeActivity::class.java))
        }
        finish()
    }
}
