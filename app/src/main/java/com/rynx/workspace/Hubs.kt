package com.rynx.workspace

import android.content.Context
import android.content.Intent

/** The hubs on the home screen, and the one way to open them. */
internal object Hubs {
    private const val LIST = "hubs"

    /** Older installs only stored a count. */
    fun active(settings: Settings): List<Int> =
        settings.string(LIST, "").split(",").mapNotNull { it.toIntOrNull() }
            .filter { it in 1..Settings.MAX_HUBS }.distinct().sorted()
            .ifEmpty { (1..settings.number(Settings.HUB_COUNT, 8).coerceIn(8, Settings.MAX_HUBS)).toList() }

    fun save(settings: Settings, ids: List<Int>) = settings.put(LIST, ids.joinToString(","))

    fun name(context: Context, id: Int): String =
        context.getSharedPreferences("workspace_labels", Context.MODE_PRIVATE).getString("name_$id", null)
            ?: HomeActivity.DEFAULT_NAMES[id - 1]

    /** A hub that is already open is brought forward with its pages, not started a second time. */
    fun open(context: Context, id: Int, url: String? = null) {
        val target = if (id == 0) IncognitoActivity::class.java else HUB_ACTIVITIES[id - 1]
        context.startActivity(Intent(context, target).apply {
            addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(WorkspaceActivity.EXTRA_WORKSPACE_ID, id)
            putExtra(WorkspaceActivity.EXTRA_WORKSPACE_NAME, if (id == 0) "Incognito" else name(context, id))
            putExtra(WorkspaceActivity.EXTRA_URL, url)
        })
    }
}
