package com.rynx.workspace

import android.app.Activity
import android.content.res.ColorStateList
import android.net.Uri
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout

private val SOFT = (ACCENT and 0x00FFFFFF) or 0x1F000000

internal fun Activity.glyph(icon: Int, color: Int, size: Int, pad: Int = 0) = ImageView(this).apply {
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(color)
    setPadding(px(pad), px(pad), px(pad), px(pad))
    layoutParams = LinearLayout.LayoutParams(px(size), px(size))
}

private fun Activity.twoLines(title: String, sub: String) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    listOf(label(title, 14f), label(sub, 12f, MUTED)).forEach {
        it.setSingleLine()
        it.ellipsize = TextUtils.TruncateAt.END
        addView(it)
    }
}

private fun host(url: String) = Uri.parse(url).host?.removePrefix("www.") ?: url

/** History and bookmarks: live search, site icons, one tap to remove. */
internal fun Activity.pageList(
    title: String, pages: List<Page>, icon: Int,
    onOpen: (String) -> Unit, onRemove: (String) -> Unit, onClear: (() -> Unit)?
) {
    bottomDialog(title) { column, dialog ->
        val items = pages.toMutableList()
        val search = field("Search ${title.lowercase()}")
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun fill() {
            list.removeAllViews()
            val query = search.text.toString().trim()
            val shown = items.filter { it.title.contains(query, true) || it.url.contains(query, true) }.take(80)
            if (shown.isEmpty()) {
                list.addView(glyph(icon, MUTED, 56, 12), LinearLayout.LayoutParams(px(56), px(56)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(24) })
                list.addView(label(if (query.isEmpty()) "Nothing here yet" else "No matches", 14f, MUTED).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, px(24))
                })
            }
            shown.forEach { page ->
                val row = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = px(60)
                    setPadding(px(8), 0, 0, 0)
                    setOnClickListener { dialog.dismiss(); onOpen(page.url) }
                }
                row.addView(siteTile(page.title, page.url, 40), LinearLayout.LayoutParams(px(40), px(40)))
                row.addView(twoLines(page.title, host(page.url)), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(14) })
                row.addView(glyph(R.drawable.ic_close, MUTED, 40, 11).apply {
                    contentDescription = "Remove"
                    setOnClickListener { items.remove(page); onRemove(page.url); fill() }
                })
                list.addView(row)
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = fill()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        column.addView(search)
        column.addView(list)
        onClear?.let { clear ->
            column.addView(label("Clear history", 14f, DANGER, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, px(14), 0, px(6))
                setOnClickListener { dialog.dismiss(); modal("Clear history?", "Clear", danger = true) { clear() } }
            })
        }
        fill()
    }
}

/** Suggestion rows; a row with a blank url is the "search the web" row. */
internal fun Activity.suggestionAdapter(pages: List<Page>, words: List<String>, query: String) = object : BaseAdapter() {
    override fun getCount() = pages.size + words.size + 1
    override fun getItem(position: Int) = position
    override fun getItemId(position: Int) = position.toLong()
    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val page = pages.getOrNull(position)
        val word = words.getOrNull(position - pages.size)
        val row = LinearLayout(this@suggestionAdapter).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(56)
            setPadding(px(14), px(6), px(14), px(6))
        }
        row.addView(glyph(if (page == null) R.drawable.ic_search else R.drawable.ic_history, if (page == null) ACCENT else MUTED, 20))
        row.addView(twoLines(page?.title ?: word ?: query, page?.let { host(it.url) } ?: "Search the web"),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(14) })
        return row
    }
}

internal fun Activity.lockView(forgot: (() -> Unit)?, unlock: () -> Unit): View {
    val screen = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(screenColor())
        setPadding(px(32), px(32), px(32), px(32))
    }
    fun gap(top: Int, width: Int = -2, height: Int = -2) =
        LinearLayout.LayoutParams(width, height).apply { topMargin = px(top) }
    screen.addView(glyph(R.drawable.ic_lock, ACCENT, 88, 26).apply { background = panel(SOFT, 44) }, gap(0, px(88), px(88)))
    screen.addView(label("Launchpad is locked", 20f, TEXT, bold = true), gap(24))
    screen.addView(label("Verify it\u2019s you to continue", 14f, MUTED), gap(6))
    val button = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        background = ripple(ACCENT, 27)
        setOnClickListener { unlock() }
    }
    button.addView(glyph(R.drawable.ic_finger, BG, 22))
    button.addView(label("Unlock", 15f, BG, bold = true).apply { setPadding(px(10), 0, 0, 0) })
    screen.addView(button, gap(36, -1, px(54)))
    forgot?.let { run ->
        screen.addView(label("Forgot password?", 14f, ACCENT).apply {
            setPadding(px(16), px(12), px(16), px(12))
            setOnClickListener { run() }
        }, gap(10))
    }
    return screen
}
