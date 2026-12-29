package com.rynx.workspace

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings as SystemSettings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView

class SettingsActivity : Activity() {
    private val settings by lazy { Settings(this) }
    private var content: LinearLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        applyTheme()
        super.onCreate(savedInstanceState)
        render()
    }

    /** One screen for the life of the activity. */
    private fun buildPage(): LinearLayout {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), px(8), px(14), px(32))
        }
        val view = ScrollView(this).apply {
            setBackgroundColor(screenColor())
            addView(column)
        }
        applyInsets(view)
        setContentView(view)
        return column
    }

    /** Refills the screen in place, so changing a setting does not flicker. */
    private fun render() {
        val page = content ?: buildPage().also { content = it }
        page.removeAllViews()
        page.addView(iconButton(R.drawable.ic_back, "Back") { finish() })
        page.addView(label("Settings", 30f, bold = true).apply {
            typeface = resources.getFont(R.font.app_medium)
            setPadding(px(8), px(20), 0, 0)
        })

        group(page, "Appearance", listOf(
            choice(R.drawable.ic_set_toolbar, "Toolbar Position", Settings.TOOLBAR, "Top", listOf("Top", "Bottom")) { render() },
            choice(R.drawable.ic_set_sort, "Sort Hubs", Settings.SORT, "Number", listOf("Number", "Name", "Recent")) { render() }
        ))

        group(page, "Browsing", listOf(
            choice(R.drawable.ic_set_search, "Search Engine", Settings.SEARCH, "Google",
                Settings.SEARCH_ENGINES.keys.toList()) { render() },
            toggle(R.drawable.ic_set_search, "Search Suggestions", "Sends what you type to the search engine",
                Settings.SUGGEST, true),
            toggle(R.drawable.ic_set_shield, "Tracking Protection", "Removes tracking parameters from links",
                Settings.TRACKING, true),
            toggle(R.drawable.ic_set_open, "Open Downloaded Files", "When the Hub is still on screen",
                Settings.OPEN_DOWNLOADS, false),
            base(R.drawable.ic_set_block, "Website Blocking", blockingStatus()),
            row(R.drawable.ic_set_shield, "Site Permissions", "${settings.count(SiteRules.PERMISSION)} saved choices") {
                modal("Reset site permissions?", "Reset",
                    "Every site will ask again for camera, microphone and location.") {
                    settings.removePrefix(SiteRules.PERMISSION)
                    render()
                }
            },
            row(R.drawable.ic_set_browser, "Default Browser", "Pick a Hub for each link") {
                runCatching { startActivity(Intent(SystemSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
            }
        ))

        group(page, "Downloads", listOf(
            row(R.drawable.ic_download, "Download Location", SaveLocation.describe(this, settings)) {
                pick("Save files to", SaveLocation.options(this), SaveLocation.current(this, settings)) {
                    settings.put(SaveLocation.KEY, it)
                    render()
                }
            }
        ))

        group(page, "Web Pages", listOf(
            choice(R.drawable.ic_set_text, "Text Size", "text", "100%", listOf("80%", "100%", "120%", "150%")) { render() },
            toggle(R.drawable.ic_set_dark, "Dark Web Pages", "Darkens sites that have no dark theme", "dark", false),
            toggle(R.drawable.ic_set_saver, "Data Saver", "Does not load images", "saver", false),
            toggle(R.drawable.ic_set_pull, "Pull to Refresh", "Drag down at the top of a page", "pull", true),
            row(R.drawable.ic_set_agent, "Custom User Agent", settings.string("agent", "").ifEmpty { "Default" }.take(40)) {
                val input = field("Empty for default", settings.string("agent", ""))
                modal("User agent", "Save", fields = listOf(input)) {
                    settings.put("agent", input.text.toString().trim())
                    render()
                }
            }
        ))

        val scripts = settings.scripts()
        val rows = scripts.mapIndexed { index, script ->
            row(R.drawable.ic_set_script, script.name, (if (script.on) "On" else "Off") + " · " + script.site) {
                scriptMenu(index, script)
            }
        }
        group(page, "User Scripts", rows + row(R.drawable.ic_set_add, "Add Script", "Runs after a page loads") {
            editScript(-1, Script("", "*", "", true))
        })

        // Shows which build is really installed.
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        page.addView(label("rynx VYRA $version · Android ${Build.VERSION.RELEASE}", 12f, MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(24), 0, 0)
        })
    }

    private fun blockingStatus(): String {
        val count = Managed.load(this).blockedCount
        return if (count == 0) "No rules from a device policy" else "$count blocked by your device policy"
    }

    /** Each setting is its own card. The ends of a section are rounder than the joins. */
    private fun group(page: LinearLayout, title: String, rows: List<View>) {
        page.addView(label(title, 14f, ACCENT, bold = true).apply { setPadding(px(10), px(22), 0, px(10)) })
        rows.forEachIndexed { index, row ->
            val top = px(if (index == 0) 22 else 6).toFloat()
            val bottom = px(if (index == rows.lastIndex) 22 else 6).toFloat()
            val shape = GradientDrawable().apply {
                setColor(SURFACE)
                cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
            }
            row.background = RippleDrawable(ColorStateList.valueOf(RIPPLE), shape, null)
            page.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(3) })
        }
    }

    private fun base(icon: Int, title: String, subtitle: String?) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = px(76)
        pressable()
        setPadding(px(18), px(14), px(16), px(14))
        // White glyph on a coloured rounded tile.
        addView(ImageView(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(android.graphics.Color.WHITE)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(px(9), px(9), px(9), px(9))
            val base = tileColor(icon)
            fun mix(a: Int, b: Int) = (a * 4 + b) / 5
            val light = android.graphics.Color.rgb(mix(android.graphics.Color.red(base), 255),
                mix(android.graphics.Color.green(base), 255), mix(android.graphics.Color.blue(base), 255))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(light, base)
            ).apply { cornerRadius = px(12).toFloat() }
        }, LinearLayout.LayoutParams(px(40), px(40)))
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), 0, px(10), 0)
        }
        texts.addView(label(title, 16f, bold = true))
        if (subtitle != null) texts.addView(label(subtitle, 13f, MUTED))
        addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
    }

    /** One colour per kind of setting. */
    private fun tileColor(icon: Int) = when (icon) {
        R.drawable.ic_set_toolbar, R.drawable.ic_set_search, R.drawable.ic_set_browser -> 0xFF4C6FFF.toInt()
        R.drawable.ic_set_sort, R.drawable.ic_set_text, R.drawable.ic_set_agent -> 0xFF7C5CFF.toInt()
        R.drawable.ic_set_shield, R.drawable.ic_set_saver -> 0xFF17A673.toInt()
        R.drawable.ic_set_open, R.drawable.ic_download, R.drawable.ic_set_pull -> 0xFF0E93B5.toInt()
        R.drawable.ic_set_block, R.drawable.ic_delete -> 0xFFD9485F.toInt()
        R.drawable.ic_set_dark -> 0xFF5B5BD6.toInt()
        R.drawable.ic_set_script, R.drawable.ic_set_add -> 0xFFD97706.toInt()
        else -> 0xFF5A6172.toInt()
    }

    private fun chevron() = ImageView(this).apply {
        setImageResource(R.drawable.ic_chevron)
        imageTintList = ColorStateList.valueOf(MUTED)
        layoutParams = LinearLayout.LayoutParams(px(18), px(18)).apply { marginStart = px(6) }
    }

    private fun choice(
        icon: Int, title: String, key: String, fallback: String, options: List<String>, done: () -> Unit
    ): View {
        val current = settings.string(key, fallback)
        return base(icon, title, current).apply {
            addView(chevron())
            setOnClickListener {
                pick(title, options, current) { settings.put(key, it); done() }
            }
        }
    }

    private fun row(icon: Int, title: String, subtitle: String, action: () -> Unit) =
        base(icon, title, subtitle).apply {
            addView(chevron())
            setOnClickListener { action() }
        }

    private fun toggle(icon: Int, title: String, subtitle: String, key: String, fallback: Boolean): View {
        val row = base(icon, title, subtitle)
        val switch = toggleSwitch(settings.flag(key, fallback)) { settings.put(key, it) }
        row.addView(switch)
        row.setOnClickListener { switch.toggle() }
        return row
    }

    private fun scriptMenu(index: Int, script: Script) {
        val list = settings.scripts().toMutableList()
        fun save() {
            settings.saveScripts(list)
            render()
        }
        sheet(script.name, listOf(
            Action(R.drawable.ic_reload, if (script.on) "Turn off" else "Turn on") {
                list[index] = script.copy(on = !script.on)
                save()
            },
            Action(R.drawable.ic_edit, "Edit") { editScript(index, script) },
            Action(R.drawable.ic_delete, "Delete", DANGER) {
                list.removeAt(index)
                save()
            }
        ))
    }

    private fun editScript(index: Int, script: Script) {
        val name = field("Name", script.name)
        val site = field("Site, e.g. youtube.com, or * for all", script.site)
        val code = field("JavaScript", script.code).apply {
            setSingleLine(false)
            minLines = 5
            maxLines = 10
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        modal("Only add scripts you trust", "Save", fields = listOf(name, site, code)) {
            val new = Script(
                name.text.toString().trim().ifEmpty { "Script" },
                site.text.toString().trim().lowercase().ifEmpty { "*" },
                code.text.toString(),
                script.on
            )
            val list = settings.scripts().toMutableList()
            if (index < 0) list.add(new) else list[index] = new
            settings.saveScripts(list)
            render()
        }
    }
}
