package com.rynx.workspace

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import android.widget.Checkable

/**
 * The app's own switch. Off: a hollow track with a small dot. On: a filled track with a larger
 * white knob. The knob stretches a little while it travels.
 */
internal class PremiumSwitch(
    context: Context, checked: Boolean, private val changed: (Boolean) -> Unit
) : View(context), Checkable {
    private var on = checked
    private var position = if (checked) 1f else 0f
    private var animator: ValueAnimator? = null
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = RectF()
    private val knob = RectF()
    private val fill = LinearGradient(0f, 0f, 46 * dp, 28 * dp,
        0xFF9AAAFF.toInt(), 0xFF6F82F0.toInt(), Shader.TileMode.CLAMP)

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener { toggle() }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension((52 * dp).toInt(), (40 * dp).toInt())

    override fun isChecked() = on

    override fun toggle() = setChecked(!on)

    override fun setChecked(checked: Boolean) {
        if (on == checked) return
        on = checked
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        animator?.cancel()
        animator = ValueAnimator.ofFloat(position, if (checked) 1f else 0f).apply {
            duration = 240
            interpolator = PathInterpolator(0.3f, 0f, 0.1f, 1f)
            addUpdateListener { position = it.animatedValue as Float; invalidate() }
            start()
        }
        changed(checked)
    }

    override fun onDraw(canvas: Canvas) {
        val left = (width - 46 * dp) / 2
        val top = (height - 28 * dp) / 2
        track.set(left, top, left + 46 * dp, top + 28 * dp)
        val round = 14 * dp

        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = 0xFF10121B.toInt()
        canvas.drawRoundRect(track, round, round, paint)

        // Filled track fades in over the hollow one.
        paint.shader = fill
        paint.alpha = (position * 255).toInt()
        canvas.save()
        canvas.translate(left, top)
        canvas.drawRoundRect(0f, 0f, 46 * dp, 28 * dp, round, round, paint)
        canvas.restore()
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * dp
        paint.color = 0xFF3A3F55.toInt()
        paint.alpha = ((1 - position) * 255).toInt()
        track.inset(0.75f * dp, 0.75f * dp)
        canvas.drawRoundRect(track, round, round, paint)

        // Knob: 14dp when off, 22dp when on, stretched mid-way.
        val size = (14 + 8 * position) * dp
        val stretch = 5 * dp * (1 - kotlin.math.abs(2 * position - 1))
        val from = left + 14 * dp
        val centre = from + (18 * dp) * position
        val x = if (layoutDirection == LAYOUT_DIRECTION_RTL) left * 2 + 46 * dp - centre else centre
        val y = height / 2f
        knob.set(x - (size + stretch) / 2, y - size / 2, x + (size + stretch) / 2, y + size / 2)
        paint.style = Paint.Style.FILL
        if (position > 0f) {
            paint.color = 0x33000000
            paint.alpha = (position * 51).toInt()
            knob.offset(0f, 1.5f * dp)
            canvas.drawRoundRect(knob, size / 2, size / 2, paint)
            knob.offset(0f, -1.5f * dp)
        }
        paint.color = blend(0xFF8D929B.toInt(), 0xFFFFFFFF.toInt(), position)
        canvas.drawRoundRect(knob, size / 2, size / 2, paint)
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun mix(shift: Int) = (((a shr shift and 0xFF) * (1 - t) + (b shr shift and 0xFF) * t).toInt()) shl shift
        return mix(24) or mix(16) or mix(8) or mix(0)
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.Switch"

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        info.isChecked = on
    }
}
