package com.rynx.workspace

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Bundle
import android.text.TextUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import java.io.File

class HomeActivity : Activity() {
    private val labels by lazy { getSharedPreferences("workspace_labels", MODE_PRIVATE) }
    private val settings by lazy { Settings(this) }
    private var page: LinearLayout? = null
    private var tagFilter: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        applyTheme()
        super.onCreate(savedInstanceState)
        render()
    }

    override fun onResume() {
        super.onResume()
        // Rebuild only when something shown here has changed, to avoid a flash on return.
        if (signature() != shown) render()
    }

    private var shown = ""

    private fun signature() = listOf(
        Managed.load(this).incognitoOff, settings.string(Settings.SORT, "Number"), hubIds(), hubIds().map { HubUser.read(this, it) }
    ).toString()

    private fun activeIds() = Hubs.active(settings)

    private fun hubIds(): List<Int> {
        val ids = activeIds()
        return when (settings.string(Settings.SORT, "Number")) {
            "Name" -> ids.sortedBy { nameOf(it).lowercase() }
            "Recent" -> ids.sortedByDescending { File(filesDir, "last_$it").lastModified() }
            else -> ids
        }
    }

    private fun nameOf(id: Int) = Hubs.name(this, id)
    private fun tagOf(id: Int) = settings.string("tag_$id", "")
    private fun colorOf(id: Int) = hubColor(settings, id)

    /** One screen for the life of the activity. */
    private fun buildPage(): LinearLayout {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), px(12), px(14), px(24))
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(screenColor())
            clipToPadding = false
            addView(column)
        }
        applyInsets(scroll)
        setContentView(scroll)
        return column
    }

    /** Refills the screen in place, so nothing flickers and the scroll position stays. */
    private fun render() {
        shown = signature()
        val content = page ?: buildPage().also { page = it }
        content.removeAllViews()

        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(6), px(8), 0, 0)
        }
        header.addView(label("rynx VYRA", 26f, android.graphics.Color.WHITE).apply {
            typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL)
            letterSpacing = -0.02f
            maxLines = 1
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val apps = iconButton(R.drawable.ic_apps, "Launchpad") {
            startActivity(Intent(this, LaunchpadActivity::class.java))
        }
        header.addView(apps)
        if (!Managed.load(this).incognitoOff) {
            header.addView(iconButton(R.drawable.ic_incognito, "Incognito") { openHub(0) })
        }
        header.addView(iconButton(R.drawable.ic_download, "Downloads") {
            startActivity(Intent(this, DownloadsActivity::class.java))
        })
        header.addView(iconButton(R.drawable.ic_menu, "Settings") {
            startActivity(Intent(this, SettingsActivity::class.java))
        })
        content.addView(header)
        val hint = label("Touch and hold a Hub to edit", 11f, MUTED).apply { setPadding(0, 0, 0, px(14)) }
        content.addView(hint)
        // Starts exactly under the Launchpad (grid) icon on every screen width.
        apps.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val size = apps.drawable.intrinsicWidth
            val icon = left + (right - left - size) / 2 + size / 6
            // Never past the screen edge (narrow phones, large font size).
            val room = hint.width - hint.paint.measureText(hint.text.toString())
            hint.translationX = if (hint.width > 0) minOf(icon.toFloat(), maxOf(0f, room)) else icon.toFloat()
        }

        val all = hubIds()
        val tags = all.map(::tagOf).filter { it.isNotEmpty() }.distinct()
        if (tagFilter !in tags) tagFilter = null
        if (tags.isNotEmpty()) content.addView(chips(tags))

        val visible = all.filter { tagFilter == null || tagOf(it) == tagFilter }
        visible.chunked(4).forEach { group ->
            val row = LinearLayout(this)
            group.forEach { row.addView(card(it), LinearLayout.LayoutParams(0, -2, 1f)) }
            repeat(4 - group.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            content.addView(row)
        }

        val free = (1..Settings.MAX_HUBS).firstOrNull { it !in activeIds() }
        if (free != null) {
            content.addView(label("+  Add Hub", 14f, ACCENT, bold = true).apply {
                gravity = Gravity.CENTER
                background = glass(16)
                setPadding(0, px(16), 0, px(16))
                setOnClickListener {
                    Hubs.save(settings, activeIds() + free)
                    getSystemService(ShortcutManager::class.java).enableShortcuts(listOf("hub_$free"))
                    render()
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(px(5), px(8), px(5), 0) })
        }
    }

    private fun chips(tags: List<String>): View {
        val row = LinearLayout(this).apply { setPadding(px(5), 0, 0, px(8)) }
        (listOf<String?>(null) + tags).forEach { tag ->
            val selected = tag == tagFilter
            row.addView(label(tag ?: "All", 13f, if (selected) ACCENT else MUTED).apply {
                background = ripple(SURFACE, 16)
                setPadding(px(14), px(7), px(14), px(7))
                setOnClickListener { tagFilter = tag; render() }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8) })
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    /** Icon, name and masked username. Long press for options. */
    private fun card(id: Int): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(px(4), px(12), px(4), px(12))
        val logo = hubLogo(id)
        val mark = if (logo != null) logoView(logo)
        else label(nameOf(id).trim().take(1).uppercase(), 30f, colorOf(id), bold = true).apply {
            gravity = Gravity.CENTER
        }
        addView(mark, LinearLayout.LayoutParams(px(56), px(56)))
        fun line(text: String, size: Float, color: Int, top: Int) {
            addView(label(text, size, color).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, px(top), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
        }
        line(nameOf(id), 13f, TEXT, 8)
        val user = HubUser.read(context, id)
        if (user.isNotEmpty()) {
            // A small see-through pill, so the username reads as an account tag and not a second name.
            addView(label(user.removeSuffix("**") + "••", 10.5f, android.graphics.Color.WHITE).apply {
                maxLines = 1
                setPadding(px(8), px(2), px(8), px(3))
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = px(20).toFloat()
                    setColor(0x26FFFFFF)
                }
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(5) })
        }
        contentDescription = "${nameOf(id)} $user"
        pressable()
        setOnClickListener { openHub(id) }
        setOnLongClickListener { options(id); true }
    }

    private fun openHub(id: Int) {
        Hubs.open(this, id)
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.fade_in, R.anim.hold)
    }

    private fun size(id: Int): String {
        val bytes = listOf(File(dataDir, "app_webview_workspace$id"), File(cacheDir, "WebView_workspace$id"))
            .sumOf { dir -> dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() } }
        return Formatter.formatShortFileSize(this, bytes)
    }

    /** Opens at once; the storage size is added when it has been counted, off the UI thread. */
    private fun options(id: Int) {
        val name = nameOf(id)
        val title = sheet(name, actionsFor(id))
        Thread {
            val used = size(id)
            title.post { title.text = "$name · $used" }
        }.start()
    }

    private fun actionsFor(id: Int): List<Action> = listOfNotNull(
        Action(R.drawable.ic_open, "Open") { openHub(id) },
        Action(R.drawable.ic_edit, "Rename") {
            ask("Rename Hub", nameOf(id)) {
                if (it.isNotEmpty()) labels.edit().putString("name_$id", it).apply()
                render()
            }
        },
        Action(R.drawable.ic_tag, "Tag") {
            ask("Tag, e.g. Work (empty to remove)", tagOf(id)) {
                settings.put("tag_$id", it)
                render()
            }
        },
        if (hubLogo(id) != null) null else Action(R.drawable.ic_palette, "Change colour", colorOf(id)) {
            settings.put("color_$id", (settings.number("color_$id", id - 1) + 1) % HUB_COLORS.size)
            render()
        },
        Action(R.drawable.ic_home, "Add to home screen") { pin(id) },
        Action(R.drawable.ic_close, "Clear cache") { wipe(id) { HubData.clearCache(this, id) } },
        Action(R.drawable.ic_delete, "Clear cookies", DANGER) {
            confirm("Sign out of all sites in ${nameOf(id)}?") { wipe(id) { HubData.clearCookies(this, id) } }
        },
        Action(R.drawable.ic_delete, "Clear all data", DANGER) {
            confirm("Remove logins, cookies and site data of ${nameOf(id)}?") { wipe(id) { HubData.clearAll(this, id) } }
        },
        if (activeIds().size == 1) null else Action(R.drawable.ic_close, "Remove Hub", DANGER) {
            modal("Remove ${nameOf(id)}?", "Remove",
                "Its logins, site data, shortcuts and name are deleted.", danger = true) { removeHub(id) }
        }
    )

    /** Clears in place: no other screen opens. */
    private fun wipe(id: Int, clear: () -> Unit) {
        clear()
        Toast.makeText(this, "${nameOf(id)} cleared", Toast.LENGTH_SHORT).show()
        render()
    }

    private fun removeHub(id: Int) {
        val left = activeIds() - id
        HubData.remove(this, id)
        Launchpad.removeHub(this, id)
        Hubs.save(settings, left)
        settings.put("tag_$id", "")
        settings.put("color_$id", id - 1)
        labels.edit().remove("name_$id").apply()
        getSystemService(ShortcutManager::class.java).disableShortcuts(listOf("hub_$id"))
        render()
    }

    private fun pin(id: Int) {
        val manager = getSystemService(ShortcutManager::class.java)
        if (!manager.isRequestPinShortcutSupported) {
            Toast.makeText(this, "This launcher does not support shortcuts", Toast.LENGTH_SHORT).show()
            return
        }
        val open = Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).putExtra(EXTRA_HUB, id)
        manager.requestPinShortcut(
            ShortcutInfo.Builder(this, "hub_$id")
                .setShortLabel(nameOf(id))
                .setIcon(shortcutIcon(id))
                .setIntent(open)
                .build(),
            null
        )
    }

    /** The hub's own logo on the app's dark background. */
    private fun shortcutIcon(id: Int): Icon {
        val logo = hubLogo(id) ?: return Icon.createWithResource(this, R.mipmap.ic_launcher)
        val bitmap = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(getColor(R.color.launcher_background))
        getDrawable(logo)?.apply {
            setBounds(96, 96, 336, 336)
            draw(canvas)
        }
        return Icon.createWithAdaptiveBitmap(bitmap)
    }

    private fun confirm(message: String, action: () -> Unit) =
        modal("Clear data?", "Clear", message, danger = true, action = action)

    private fun ask(title: String, value: String, done: (String) -> Unit) {
        val input = field(title, value)
        modal(title, "Save", fields = listOf(input)) { done(input.text.toString().trim().take(32)) }
    }

    companion object {
        const val EXTRA_HUB = "hub"
        internal val DEFAULT_NAMES = listOf(
            "Nova", "Orbit", "Pulse", "Cipher", "Atlas", "Vertex", "Echo", "Zenith", "Comet", "Quartz",
            "Ember", "Drift", "Halo", "Onyx", "Prism", "Sable", "Tide", "Umbra", "Volt", "Zephyr"
        )
    }
}
