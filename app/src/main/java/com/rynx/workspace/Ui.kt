package com.rynx.workspace

import android.animation.AnimatorInflater
import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Insets
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

// Solid surfaces with hairline borders over the app wallpaper.
internal val BG = 0xFF0B0C14.toInt()
internal val SURFACE = 0xFF161824.toInt()
internal val BORDER = 0xFF232637.toInt()
internal val TEXT = 0xFFECEDEF.toInt()
internal val MUTED = 0xFF8D929B.toInt()
internal val ACCENT = 0xFF8B9DFF.toInt()
internal val DANGER = 0xFFE5737A.toInt()
internal val RIPPLE = 0x3D8B9DFF

/** Call before super.onCreate. The app has one look: dark. */
internal fun Activity.applyTheme() {
    setTheme(R.style.Theme_Rynx)
    showWallpaper()
    window.statusBarColor = Color.TRANSPARENT
    window.navigationBarColor = Color.TRANSPARENT
    // Android 15 always draws under the system bars. Asking for the same below it lets applyInsets
    // decide what stays clear, so pages can reach the bottom edge on Android 11 to 14 too.
    @Suppress("DEPRECATION")
    if (Build.VERSION.SDK_INT >= 30) {
        window.setDecorFitsSystemWindows(false)
        // Without this the keyboard may not be reported to applyInsets, and could cover a field.
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
    if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
}

internal fun Activity.showWallpaper() = window.setBackgroundDrawable(
    CoverDrawable(wallpaper(R.drawable.bg_app), resources.displayMetrics.heightPixels)
)

private val wallpapers = HashMap<Int, Bitmap>()

/** Decoded once per process, not on every screen. */
private fun Activity.wallpaper(id: Int) =
    wallpapers.getOrPut(id) { BitmapFactory.decodeResource(resources, id) }

/** Screen backgrounds stay clear so the wallpaper shows through. */
internal fun screenColor() = Color.TRANSPARENT

/** Fills the window without stretching the picture (centre crop). Wide windows get it flipped on its diagonal. */
private class CoverDrawable(private val bitmap: Bitmap, private val screenHeight: Int) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    override fun draw(canvas: Canvas) {
        // Swapping x and y turns the tall picture wide, with its curves still in opposite corners.
        val wide = bounds.width() > bounds.height()
        val sourceWidth = if (wide) bitmap.height else bitmap.width
        val sourceHeight = if (wide) bitmap.width else bitmap.height
        // Sized to the screen, so the picture does not jump when the keyboard shrinks the window.
        val height = if (bounds.height() > bounds.width()) maxOf(bounds.height(), screenHeight) else bounds.height()
        val scale = maxOf(bounds.width().toFloat() / sourceWidth, height.toFloat() / sourceHeight)
        val w = sourceWidth * scale
        val h = sourceHeight * scale
        val left = bounds.exactCenterX() - w / 2
        val top = bounds.top + (height - h) / 2
        if (wide) {
            val flip = Matrix().apply { setValues(floatArrayOf(0f, scale, left, scale, 0f, top, 0f, 0f, 1f)) }
            canvas.drawBitmap(bitmap, flip, paint)
        } else canvas.drawBitmap(bitmap, null, RectF(left, top, left + w, top + h), paint)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}

internal fun hubColor(settings: Settings, id: Int): Int =
    if (id == 0) MUTED
    else if (id >= FIRST_GLOW_HUB) GLOW_COLORS[id - FIRST_GLOW_HUB]
    else HUB_COLORS[(if (hubLogo(id) != null) id - 1 else settings.number("color_$id", id - 1)) % HUB_COLORS.size]

/** Muted accents, in the same order as the hub logos. */
internal val HUB_COLORS = intArrayOf(
    0xFF8E5CF0.toInt(), 0xFF34C6D8.toInt(), 0xFFD3A45C.toInt(), 0xFF9E82CF.toInt(),
    0xFF57AFC4.toInt(), 0xFFCB717C.toInt(), 0xFF83BA6C.toInt(), 0xFF9079CC.toInt()
)

private val HUB_LOGOS = intArrayOf(
    R.drawable.hub_nova, R.drawable.hub_orbit, R.drawable.hub_pulse, R.drawable.hub_cipher,
    R.drawable.hub_atlas, R.drawable.hub_vertex, R.drawable.hub_echo, R.drawable.hub_zenith
)

/** Hubs 9 to 20, Comet to Zephyr. */
private const val FIRST_GLOW_HUB = 9

private val GLOW_LOGOS = intArrayOf(
    R.drawable.hub_comet, R.drawable.hub_quartz, R.drawable.hub_ember, R.drawable.hub_drift, R.drawable.hub_halo, R.drawable.hub_onyx,
    R.drawable.hub_prism, R.drawable.hub_sable, R.drawable.hub_tide, R.drawable.hub_umbra,
    R.drawable.hub_volt, R.drawable.hub_zephyr
)

private val GLOW_COLORS = intArrayOf(
    0xFFA65CF0.toInt(), 0xFF6C8CF0.toInt(), 0xFFF59A23.toInt(), 0xFF9165E8.toInt(), 0xFF3AA8F0.toInt(), 0xFFE0447C.toInt(),
    0xFF8C7BF0.toInt(), 0xFFA9ABC4.toInt(), 0xFF35B4E8.toInt(), 0xFF8A5BD6.toInt(),
    0xFFEFA02E.toInt(), 0xFF9B6CF0.toInt()
)

/** Every hub from 1 to 20 has a logo. */
internal fun hubLogo(id: Int): Int? = HUB_LOGOS.getOrNull(id - 1) ?: GLOW_LOGOS.getOrNull(id - FIRST_GLOW_HUB)

/** A hub's logo. */
internal fun Activity.logoView(logo: Int) = ImageView(this).apply { setImageResource(logo) }

internal fun Activity.px(value: Int) = (value * resources.displayMetrics.density).toInt()

internal fun Activity.label(value: String, size: Float, color: Int = TEXT, bold: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = resources.getFont(if (bold) R.font.app_medium else R.font.app_regular)
    }

internal fun Activity.panel(color: Int = SURFACE, radius: Int = 16) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = px(radius).toFloat()
    setStroke(px(1), BORDER)
}

internal fun Activity.ripple(color: Int = SURFACE, radius: Int = 16) =
    RippleDrawable(ColorStateList.valueOf(RIPPLE), panel(color, radius), null)

/** See-through card: a faint light sheen with a bright hairline edge. */
internal fun Activity.glass(radius: Int = 18) = RippleDrawable(
    ColorStateList.valueOf(RIPPLE),
    GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(0x26FFFFFF, 0x0AFFFFFF, 0x14FFFFFF)
    ).apply {
        cornerRadius = px(radius).toFloat()
        setStroke(px(1), 0x40FFFFFF)
    },
    // A solid mask keeps the touch ripple visible on the faint fill.
    panel(Color.WHITE, radius)
)

internal fun Activity.iconButton(icon: Int, description: String, action: () -> Unit) =
    ImageView(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(TEXT)
        contentDescription = description
        scaleType = ImageView.ScaleType.CENTER
        pressable()
        background = RippleDrawable(
            ColorStateList.valueOf(RIPPLE), null,
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
        )
        layoutParams = LinearLayout.LayoutParams(px(44), px(44))
        setOnClickListener { action() }
    }

/** Rounded square with a single letter. */
internal fun Activity.badge(name: String, color: Int, size: Int = 44) =
    label(name.trim().take(1).uppercase(), size * 0.4f, color, bold = true).apply {
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            setColor((color and 0x00FFFFFF) or 0x22000000)
            cornerRadius = px(size / 3).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(px(size), px(size))
    }

/**
 * Keeps content clear of the system bars and keyboard. When [edgeBottom] is true the content
 * runs under the slim gesture handle, as in Chrome, so no empty strip is left below it.
 */
internal fun applyInsets(root: View, edgeBottom: () -> Boolean = { true }) {
    root.setOnApplyWindowInsetsListener { v, insets ->
        if (Build.VERSION.SDK_INT >= 30) {
            // The camera cut-out counts too, so nothing sits under it in landscape.
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
            // Three-button navigation is taller than the gesture handle and must stay clear.
            val gesture = bars.bottom <= 40 * v.resources.displayMetrics.density
            val bottom = if (edgeBottom() && gesture) 0 else bars.bottom
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bottom, keyboard))
        } else {
            @Suppress("DEPRECATION")
            v.setPadding(
                insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                insets.systemWindowInsetRight, insets.systemWindowInsetBottom
            )
        }
        if (Build.VERSION.SDK_INT < 30) return@setOnApplyWindowInsetsListener insets
        // What was padded for is used up. When the content runs under the gesture handle, the
        // WebView is still told its height, so a page can keep its bottom menu above it.
        val handle = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        if (v.paddingBottom > 0 || handle == 0) WindowInsets.CONSUMED
        else WindowInsets.Builder()
            .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, handle))
            .build()
    }
}

internal class Action(
    val icon: Int,
    val title: String,
    val color: Int = TEXT,
    val close: (() -> Unit)? = null,
    val run: () -> Unit
)

internal fun View.pressable() {
    stateListAnimator = AnimatorInflater.loadStateListAnimator(context, R.animator.press)
}

/** Site icon in a soft tile. The letter shows until the icon arrives. */
internal fun Activity.siteTile(name: String, url: String, size: Int = 56) = FrameLayout(this).apply {
    background = panel(SURFACE, size / 3)
    val letter = label(name.take(1).uppercase(), size * 0.34f, MUTED, bold = true).apply { gravity = Gravity.CENTER }
    addView(letter, FrameLayout.LayoutParams(-1, -1))
    // Rounded corners, so icons with a solid square background do not look pasted on.
    val image = ImageView(context).apply {
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, px(8).toFloat())
        }
        clipToOutline = true
    }
    addView(image, FrameLayout.LayoutParams(px(size / 2), px(size / 2), Gravity.CENTER))
    Icons.load(context, url, image) { letter.visibility = View.GONE }
    layoutParams = LinearLayout.LayoutParams(px(size), px(size))
}

/** Every popup in the app: a rounded panel that rises from the bottom. */
internal fun Activity.bottomDialog(title: String, build: (LinearLayout, Dialog) -> Unit): Dialog {
    val dialog = Dialog(this)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(SURFACE)
            val r = px(28).toFloat()
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        setPadding(px(12), px(10), px(12), px(24))
    }
    column.addView(View(this).apply { background = panel(BORDER, 2) },
        LinearLayout.LayoutParams(px(36), px(4)).apply { gravity = Gravity.CENTER_HORIZONTAL })
    val header = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, px(10), px(12), px(6))
    }
    header.addView(iconButton(R.drawable.ic_back, "Back") { dialog.dismiss() }, LinearLayout.LayoutParams(px(44), px(44)))
    header.addView(label(title, 18f, bold = true).apply { tag = TITLE; setPadding(px(4), 0, 0, 0) },
        LinearLayout.LayoutParams(0, -2, 1f))
    column.addView(header)
    build(column, dialog)
    dialog.setContentView(ScrollView(this).apply { addView(column) })
    dialog.window?.setWindowAnimations(R.style.SheetAnimation)
    dialog.show()
    sheets.removeAll { !it.second.isShowing }
    sheets.add(this to dialog)
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setGravity(Gravity.BOTTOM)
        // Keeps fields and buttons above the keyboard.
        @Suppress("DEPRECATION")
        setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
    return dialog
}

private fun Activity.sheetRow(icon: Int?, title: String, color: Int) = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = px(52)
    background = RippleDrawable(ColorStateList.valueOf(RIPPLE), null, panel(Color.WHITE, 14))
    setPadding(px(12), 0, px(12), 0)
    if (icon != null) addView(ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(color)
    }, LinearLayout.LayoutParams(px(22), px(22)).apply { marginEnd = px(16) })
    addView(label(title, 15f, color).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }, LinearLayout.LayoutParams(0, -2, 1f))
}

private const val TITLE = "sheet_title"

private val sheets = mutableListOf<Pair<Activity, Dialog>>()

/** Closes every popup of this screen. */
internal fun Activity.dismissSheets() {
    val mine = sheets.filter { it.first === this }
    sheets.removeAll(mine)
    mine.forEach { if (it.second.isShowing) it.second.dismiss() }
}

/** Bottom sheet of actions. Returns the title, for text that arrives after the sheet opens. */
internal fun Activity.sheet(title: String, actions: List<Action>, closed: (() -> Unit)? = null): TextView {
    val shown = bottomDialog(title) { column, dialog ->
        actions.forEach { action ->
            val row = sheetRow(action.icon, action.title, action.color)
            row.setOnClickListener { dialog.dismiss(); action.run() }
            action.close?.let { close ->
                row.addView(iconButton(R.drawable.ic_close, "Close") { dialog.dismiss(); close() },
                    LinearLayout.LayoutParams(px(36), px(36)))
            }
            column.addView(row)
        }
    }
    closed?.let { run -> shown.setOnDismissListener { run() } }
    val heading: View = shown.window!!.decorView.findViewWithTag(TITLE)
    return heading as TextView
}

/** Single choice, with a tick on the current one. */
internal fun Activity.pick(title: String, options: List<String>, selected: String, onPick: (String) -> Unit) {
    bottomDialog(title) { column, dialog ->
        options.forEach { option ->
            val on = option == selected
            val row = sheetRow(null, option, if (on) ACCENT else TEXT)
            if (on) {
                row.background = panel((ACCENT and 0x00FFFFFF) or 0x1F000000, 14).apply { setStroke(0, 0) }
                row.addView(ImageView(this).apply {
                    setImageResource(R.drawable.ic_check)
                    imageTintList = ColorStateList.valueOf(ACCENT)
                }, LinearLayout.LayoutParams(px(22), px(22)))
            }
            row.setOnClickListener { dialog.dismiss(); onPick(option) }
            column.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(2) })
        }
    }
}

internal fun Activity.field(hintText: String, value: String = "") = EditText(this).apply {
    hint = hintText
    setText(value)
    setSingleLine()
    textSize = 15f
    typeface = resources.getFont(R.font.app_regular)
    setTextColor(TEXT)
    setHintTextColor(MUTED)
    background = panel(BG, 14)
    setPadding(px(16), px(14), px(16), px(14))
    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(10) }
}

/** Message and/or fields with Cancel and one main button. */
internal fun Activity.modal(
    title: String, positive: String, message: String? = null, fields: List<View> = emptyList(),
    danger: Boolean = false, action: () -> Unit
): Dialog {
    return bottomDialog(title) { column, dialog ->
        message?.let { column.addView(label(it, 14f, MUTED).apply { setPadding(px(12), 0, px(12), px(8)) }) }
        fields.forEach { column.addView(it) }
        val buttons = LinearLayout(this)
        fun button(text: String, fill: Int, color: Int, run: () -> Unit) = label(text, 15f, color, bold = true).apply {
            gravity = Gravity.CENTER
            background = ripple(fill, 14)
            setOnClickListener { dialog.dismiss(); run() }
        }
        buttons.addView(button("Cancel", SURFACE, TEXT) {}, LinearLayout.LayoutParams(0, px(50), 1f))
        buttons.addView(button(positive, if (danger) DANGER else ACCENT, BG, action),
            LinearLayout.LayoutParams(0, px(50), 1f).apply { marginStart = px(10) })
        column.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
    }
}

internal fun Activity.toggleSwitch(checked: Boolean, changed: (Boolean) -> Unit) =
    PremiumSwitch(this, checked, changed)

/** The page menu: frequent actions as a row of tiles, the rest as a list. */
internal fun Activity.menuSheet(title: String, quick: List<Action>, actions: List<Action>) {
    bottomDialog(title) { column, dialog ->
        if (quick.isNotEmpty()) {
            val strip = LinearLayout(this)
            quick.forEach { action ->
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = ripple(BG, 16)
                    pressable()
                    setOnClickListener { dialog.dismiss(); action.run() }
                }
                tile.addView(ImageView(this).apply {
                    setImageResource(action.icon)
                    imageTintList = ColorStateList.valueOf(TEXT)
                }, LinearLayout.LayoutParams(px(22), px(22)))
                tile.addView(label(action.title, 12f, MUTED).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, px(6), 0, 0)
                }, LinearLayout.LayoutParams(-1, -2))
                strip.addView(tile, LinearLayout.LayoutParams(0, px(72), 1f).apply { setMargins(px(4), 0, px(4), px(8)) })
            }
            column.addView(strip)
        }
        actions.forEach { action ->
            val row = sheetRow(action.icon, action.title, action.color)
            row.setOnClickListener { dialog.dismiss(); action.run() }
            column.addView(row)
        }
    }
}

internal class Option(val icon: Int, val title: String, val on: Boolean, val changed: (Boolean) -> Unit)

/** Rows with switches. */
internal fun Activity.switchSheet(title: String, options: List<Option>, closed: () -> Unit) {
    bottomDialog(title) { column, _ ->
        options.forEach { option ->
            val row = sheetRow(option.icon, option.title, TEXT)
            val switch = toggleSwitch(option.on, option.changed)
            row.addView(switch)
            row.setOnClickListener { switch.toggle() }
            column.addView(row)
        }
    }.setOnDismissListener { closed() }
}
