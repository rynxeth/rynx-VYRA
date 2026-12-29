package com.rynx.workspace

import android.app.Activity
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Everything this app has downloaded, from all hubs. */
class DownloadsActivity : Activity() {
    private lateinit var list: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private val manager by lazy { getSystemService(DOWNLOAD_SERVICE) as DownloadManager }
    private val tick = Runnable { refresh() }
    private val states = mutableMapOf<String, TextView>()
    private var shown: List<Pair<String, Int>>? = null
    /** When each download first appeared, so rows do not swap places while they progress. */
    private val started = mutableMapOf<Long, Long>()

    override fun onCreate(savedInstanceState: Bundle?) {
        applyTheme()
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(screenColor())
        }
        applyInsets(column)
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(8), px(10), px(8), px(10))
        }
        bar.addView(iconButton(R.drawable.ic_back, "Back") { finish() })
        bar.addView(label("Downloads", 20f, bold = true).apply { setPadding(px(10), 0, 0, 0) })
        column.addView(bar)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), 0, px(14), px(24))
        }
        column.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(column)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    private fun refresh() {
        handler.removeCallbacks(tick)
        val items = mutableListOf<Item>()
        manager.query(DownloadManager.Query())?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                val state = when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> Formatter.formatShortFileSize(this, done)
                    DownloadManager.STATUS_FAILED -> "Failed"
                    DownloadManager.STATUS_PAUSED -> "Waiting"
                    else -> if (total > 0) "${done * 100 / total}%" else "Downloading"
                }
                val changed = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP))
                val time = started.getOrPut(id) { changed }
                val type = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE))
                items.add(Item(
                    "download-$id",
                    c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) ?: "File",
                    state, status, time,
                    open = { open(manager.getUriForDownloadedFile(id), type) },
                    share = { share(manager.getUriForDownloadedFile(id), type) },
                    delete = { manager.remove(id) },
                    at = changed
                ))
            }
        }
        SavedFiles.list(this).forEach { file ->
            items.add(Item(
                file.key, file.name, Formatter.formatShortFileSize(this, file.size),
                DownloadManager.STATUS_SUCCESSFUL, file.time,
                open = { open(file.uri.takeIf(::exists), file.type) },
                share = { share(file.uri, file.type) },
                delete = {
                    if (!SavedFiles.delete(this, file))
                        Toast.makeText(this, "Could not delete this file", Toast.LENGTH_SHORT).show()
                }
            ))
        }
        items.sortByDescending { it.time }
        // Rows are rebuilt only when the list changes, so progress does not flicker or eat taps.
        val now = items.map { it.key to it.status }
        if (now != shown) {
            shown = now
            list.removeAllViews()
            states.clear()
            items.forEach(::addRow)
            if (items.isEmpty()) {
                list.addView(label("No downloads yet", 14f, MUTED).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, px(64), 0, 0)
                })
            }
        } else items.forEach { states[it.key]?.text = detail(it) }
        val active = items.any {
            it.status != DownloadManager.STATUS_SUCCESSFUL && it.status != DownloadManager.STATUS_FAILED
        }
        if (active) handler.postDelayed(tick, 1000)
    }

    private class Item(
        val key: String, val title: String, val state: String, val status: Int, val time: Long,
        val open: () -> Unit, val share: () -> Unit, val delete: () -> Unit,
        /** The time shown. [time] only keeps the order of the rows steady. */
        val at: Long = time
    )

    /** The line under a file name: size or progress, then when it was downloaded. */
    private fun detail(item: Item): String {
        if (item.at <= 0) return item.state
        val day = when {
            DateUtils.isToday(item.at) -> "Today"
            DateUtils.isToday(item.at + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
            else -> DateUtils.formatDateTime(this, item.at,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
        }
        // getTimeFormat follows the phone's 12 or 24 hour setting.
        return "${item.state} · $day, ${DateFormat.getTimeFormat(this).format(item.at)}"
    }

    private fun addRow(item: Item) {
        val title = item.title
        val status = item.status
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ripple()
            setPadding(px(14), px(12), px(4), px(12))
            setOnClickListener { if (status == DownloadManager.STATUS_SUCCESSFUL) item.open() }
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(title, 14f, bold = true).apply { maxLines = 2 })
        val state = label(detail(item), 12f, if (status == DownloadManager.STATUS_FAILED) DANGER else MUTED)
        states[item.key] = state
        texts.addView(state)
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        if (status == DownloadManager.STATUS_SUCCESSFUL)
            row.addView(iconButton(R.drawable.ic_share, "Share $title") { item.share() })
        row.addView(iconButton(R.drawable.ic_delete, "Delete $title") {
            modal("Delete file?", "Delete", title, danger = true) { item.delete(); refresh() }
        })
        list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(8) })
    }

    private fun exists(uri: Uri) =
        runCatching { contentResolver.openFileDescriptor(uri, "r")?.use { } != null }.getOrDefault(false)

    /** Sends the file itself to the app the person picks, with read access to this one file. */
    private fun share(uri: Uri?, type: String?) {
        if (uri == null || !exists(uri)) {
            Toast.makeText(this, "File is no longer available", Toast.LENGTH_SHORT).show()
            return
        }
        val send = Intent(Intent.ACTION_SEND)
            .setType(type?.ifEmpty { null } ?: "*/*")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("", uri)
        try {
            startActivity(Intent.createChooser(send, "Share file"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No app can share this file", Toast.LENGTH_SHORT).show()
        }
    }

    private fun open(uri: Uri?, type: String?) {
        if (uri == null) {
            Toast.makeText(this, "File is no longer available", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, type ?: "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No app can open this file", Toast.LENGTH_SHORT).show()
        }
    }
}
