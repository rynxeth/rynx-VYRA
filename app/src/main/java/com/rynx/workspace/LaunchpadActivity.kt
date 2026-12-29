package com.rynx.workspace

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

internal data class Shortcut(val name: String, val url: String, val hub: Int)

/** Site shortcuts, one entry per hub copy. */
internal object Launchpad {
    fun prefs(context: Context) = context.getSharedPreferences("launchpad", Context.MODE_PRIVATE)

    fun read(context: Context): MutableList<Shortcut> = runCatching {
        val array = JSONArray(prefs(context).getString("items", "[]"))
        MutableList(array.length()) {
            val item = array.getJSONObject(it)
            Shortcut(item.getString("name"), item.getString("url"), item.getInt("hub"))
        }
    }.getOrDefault(mutableListOf())

    fun write(context: Context, items: List<Shortcut>) {
        val array = JSONArray()
        items.forEach { array.put(JSONObject().put("name", it.name).put("url", it.url).put("hub", it.hub)) }
        prefs(context).edit().putString("items", array.toString()).apply()
    }

    fun removeHub(context: Context, id: Int) = write(context, read(context).filter { it.hub != id })
}

/** A phone style app grid: swipe between pages, each icon opens a site inside its own hub. */
class LaunchpadActivity : Activity() {
    private val settings by lazy { Settings(this) }
    private val labels by lazy { getSharedPreferences("workspace_labels", MODE_PRIVATE) }
    private var page = 0

    private val columns get() = Launchpad.prefs(this).getInt("cols", 4)
    private val rows get() = Launchpad.prefs(this).getInt("rows", 5).let {
        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) minOf(it, 3) else it
    }

    private fun nameOf(id: Int) = labels.getString("name_$id", null) ?: HomeActivity.DEFAULT_NAMES[id - 1]

    /** Same list as the home screen. */
    private fun hubs(): List<Int> = settings.string("hubs", "").split(",").mapNotNull { it.toIntOrNull() }
        .filter { it in 1..Settings.MAX_HUBS }.distinct().sorted()
        .ifEmpty { (1..settings.number(Settings.HUB_COUNT, 8).coerceIn(8, Settings.MAX_HUBS)).toList() }

    override fun onCreate(savedInstanceState: Bundle?) {
        applyTheme()
        super.onCreate(savedInstanceState)
        page = savedInstanceState?.getInt("page") ?: 0
    }

    private var asking = false

    override fun onStart() {
        super.onStart()
        // Screenshots are allowed. With a lock set, keep the grid out of the recent-apps preview (Android 13+).
        if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(AppLock.mode(this) == "off")
        if (open || AppLock.mode(this) == "off") { render(); return }
        showLock()
        if (!asking) { asking = true; AppLock.unlock(this) { opened() } }
    }

    private fun opened() { open = true; asking = false; render() }

    /** A cancelled prompt after leaving the app (e.g. while changing the lock) must not leave it open. */
    fun authFailed() {
        window.decorView.postDelayed({
            if (!hasWindowFocus() && AppLock.mode(this) != "off") { open = false; showLock() }
        }, 500)
    }

    override fun onDestroy() {
        AppLock.reset() // a prompt lost with this screen must not stop the next lock
        super.onDestroy()
    }

    override fun onStop() {
        if (!isChangingConfigurations && !AppLock.busy) {
            open = false
            asking = false
            if (AppLock.mode(this) != "off") dismissSheets()
        }
        super.onStop()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        AppLock.result(requestCode, resultCode)
    }

    private fun showLock() {
        val forgot: (() -> Unit)? = if (AppLock.mode(this) == "password") ({ AppLock.forgot(this) { opened() } }) else null
        setContentView(lockView(forgot) { AppLock.unlock(this) { opened() } })
    }

    companion object { private var open = false }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", page)
    }

    private fun render() {
        if (!open && AppLock.mode(this) != "off") { showLock(); return }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(screenColor())
            setPadding(px(10), px(8), px(10), px(8))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(iconButton(R.drawable.ic_back, "Back") { finish() })
        val title = label("Launchpad", 20f, Color.WHITE, bold = true).apply { setPadding(px(8), 0, 0, 0) }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(glassButton(R.drawable.ic_lock, "App Lock") { AppLock.settings(this) })
        header.addView(glassButton(R.drawable.ic_bold_tune, "Grid size") { gridSize() })
        header.addView(glassButton(R.drawable.ic_bold_add, "Add shortcut") { addSite() })
        root.addView(header)

        val active = hubs()
        val items = Launchpad.read(this).filter { it.hub in active }
        if (items.isNotEmpty()) {
            val hint = label("Touch and hold an app to edit", 11f, MUTED).apply { setPadding(0, px(4), 0, px(10)) }
            root.addView(hint)
            // Starts exactly under the "L" of the title.
            title.addOnLayoutChangeListener { _, left, _, _, _, _, _, _, _ ->
                hint.translationX = (left + title.paddingLeft).toFloat()
            }
        }
        val pages = items.chunked(columns * rows)
        page = page.coerceIn(0, (pages.size - 1).coerceAtLeast(0))

        if (items.isEmpty()) {
            root.addView(label("Tap + to add a site to one or more Hubs", 14f, MUTED).apply {
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            var pageWidth = resources.displayMetrics.widthPixels - px(20)
            val strip = LinearLayout(this)
            val dots = LinearLayout(this).apply { gravity = Gravity.CENTER }
            fun mark() {
                for (i in 0 until dots.childCount) dots.getChildAt(i).alpha = if (i == page) 1f else 0.3f
            }
            val pager = object : HorizontalScrollView(this) {
                private var startX = 0f
                private var startPage = 0

                fun settle(event: MotionEvent) {
                    val moved = event.x - startX
                    page = (startPage + if (moved < -px(50)) 1 else if (moved > px(50)) -1 else 0)
                        .coerceIn(0, pages.size - 1)
                    post { smoothScrollTo(page * pageWidth, 0) }
                    mark()
                }

                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        startX = event.x
                        startPage = page
                    }
                    val handled = super.dispatchTouchEvent(event)
                    if (event.actionMasked == MotionEvent.ACTION_UP ||
                        event.actionMasked == MotionEvent.ACTION_CANCEL) settle(event)
                    return handled
                }
            }
            pager.isHorizontalScrollBarEnabled = false
            pager.overScrollMode = View.OVER_SCROLL_NEVER
            pages.forEach { chunk ->
                val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                repeat(rows) { r ->
                    val line = LinearLayout(this)
                    repeat(columns) { c ->
                        val item = chunk.getOrNull(r * columns + c)
                        line.addView(if (item == null) View(this) else tile(item),
                            LinearLayout.LayoutParams(0, -1, 1f))
                    }
                    grid.addView(line, LinearLayout.LayoutParams(-1, 0, 1f))
                }
                strip.addView(grid, LinearLayout.LayoutParams(pageWidth, -1))
            }
            pager.addView(strip, FrameLayout.LayoutParams(-2, -1))
            root.addView(pager, LinearLayout.LayoutParams(-1, 0, 1f))
            if (pages.size > 1) repeat(pages.size) {
                dots.addView(View(this).apply { background = panel(Color.WHITE, 4) },
                    LinearLayout.LayoutParams(px(7), px(7)).apply { setMargins(px(4), px(8), px(4), px(8)) })
            }
            mark()
            root.addView(dots)
            pager.post {
                pageWidth = pager.width
                for (i in 0 until strip.childCount) {
                    val grid = strip.getChildAt(i)
                    grid.layoutParams = grid.layoutParams.apply { width = pageWidth }
                }
                strip.post { pager.scrollTo(page * pageWidth, 0) }
            }
        }
        applyInsets(root)
        setContentView(root)
    }

    /** Round see-through button with a heavy white icon. */
    private fun glassButton(icon: Int, description: String, action: () -> Unit) =
        iconButton(icon, description, action).apply {
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            background = RippleDrawable(ColorStateList.valueOf(RIPPLE), GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x24FFFFFF)
                setStroke(px(1), 0x30FFFFFF)
            }, null)
            layoutParams = LinearLayout.LayoutParams(px(46), px(46)).apply { marginStart = px(10) }
        }

    /** Site icon with a small hub mark, so copies of one site can be told apart. */
    private fun tile(item: Shortcut): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        val size = if (columns >= 5) 50 else 58
        val icon = FrameLayout(this@LaunchpadActivity)
        icon.addView(siteTile(item.name, item.url, size), FrameLayout.LayoutParams(px(size), px(size)))
        val logo = hubLogo(item.hub)
        val mark = if (logo != null) logoView(logo)
        else badge(nameOf(item.hub), hubColor(settings, item.hub), 20)
        icon.addView(mark, FrameLayout.LayoutParams(px(20), px(20), Gravity.BOTTOM or Gravity.END))
        addView(icon, LinearLayout.LayoutParams(px(size), px(size)))
        addView(label(item.name, 11.5f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(px(2), px(4), px(2), 0)
        }, LinearLayout.LayoutParams(-1, -2))
        contentDescription = "${item.name} in ${nameOf(item.hub)}"
        pressable()
        setOnClickListener { open(item) }
        setOnLongClickListener { options(item); true }
    }

    private fun open(item: Shortcut) {
        startActivity(Intent(this, HUB_ACTIVITIES[item.hub - 1]).apply {
            putExtra(WorkspaceActivity.EXTRA_WORKSPACE_ID, item.hub)
            putExtra(WorkspaceActivity.EXTRA_WORKSPACE_NAME, nameOf(item.hub))
            putExtra(WorkspaceActivity.EXTRA_URL, item.url)
            putExtra(WorkspaceActivity.EXTRA_REUSE_TAB, true)
        })
    }

    private fun gridSize() {
        val sizes = listOf("4 × 4", "4 × 5", "4 × 6", "5 × 4", "5 × 5", "5 × 6")
        // Tick the saved choice: landscape shows fewer rows than were chosen.
        pick("Grid (columns × rows)", sizes, "$columns × ${Launchpad.prefs(this).getInt("rows", 5)}") {
            val (c, r) = it.split(" × ").map(String::toInt)
            Launchpad.prefs(this).edit().putInt("cols", c).putInt("rows", r).apply()
            page = 0
            render()
        }
    }

    private fun addSite() {
        val presets = listOf(
            "Claude" to "https://claude.ai", "ChatGPT" to "https://chatgpt.com",
            "Gmail" to "https://mail.google.com", "YouTube" to "https://m.youtube.com",
            "GitHub" to "https://github.com", "Custom site" to ""
        )
        sheet("Add shortcut", presets.map { (name, url) ->
            Action(R.drawable.ic_globe, name) {
                if (url.isNotEmpty()) chooseHubs(name, url) else custom()
            }
        })
    }

    private fun custom() {
        val name = field("Name")
        val address = field("Website, e.g. claude.ai")
        modal("Custom site", "Next", fields = listOf(name, address)) {
            val typed = address.text.toString().trim()
            val url = if (typed.any { it.isWhitespace() } || '.' !in typed) null
            else BrowserUrl.fromAddressBar(typed, settings.searchPrefix())
            if (url == null) Toast.makeText(this, "Enter a valid address", Toast.LENGTH_SHORT).show()
            else chooseHubs(name.text.toString().trim().ifEmpty { typed.substringAfter("://").substringBefore('/') }, url)
        }
    }

    /** Switch on every hub that should get a copy; closing the sheet adds them. */
    private fun chooseHubs(name: String, url: String) {
        val have = Launchpad.read(this).filter { it.url == url }.map { it.hub }.toSet()
        val chosen = sortedSetOf<Int>()
        val options = hubs().filter { it !in have }.map { id ->
            Option(R.drawable.ic_tabs, nameOf(id), false) { on -> if (on) chosen.add(id) else chosen.remove(id) }
        }
        if (options.isEmpty()) {
            Toast.makeText(this, "$name is already in every Hub", Toast.LENGTH_SHORT).show()
            return
        }
        switchSheet("Add $name to (swipe down when done)", options) {
            if (chosen.isNotEmpty()) {
                Launchpad.write(this, Launchpad.read(this) + chosen.map { Shortcut(name, url, it) })
                render()
            }
        }
    }

    private fun options(item: Shortcut) {
        fun change(edit: (MutableList<Shortcut>) -> Unit) {
            val items = Launchpad.read(this)
            edit(items)
            Launchpad.write(this, items)
            render()
        }
        fun move(by: Int) = change { items ->
            val from = items.indexOf(item)
            val to = from + by
            if (from >= 0 && to in items.indices) items.add(to, items.removeAt(from))
        }
        sheet("${item.name} · ${nameOf(item.hub)}", listOf(
            Action(R.drawable.ic_add, "Add to more Hubs") { chooseHubs(item.name, item.url) },
            Action(R.drawable.ic_back, "Move left") { move(-1) },
            Action(R.drawable.ic_forward, "Move right") { move(1) },
            Action(R.drawable.ic_close, "Remove from this Hub", DANGER) { change { it.remove(item) } },
            Action(R.drawable.ic_delete, "Remove from all Hubs", DANGER) {
                change { items -> items.removeAll { it.url == item.url } }
            }
        ))
    }
}
