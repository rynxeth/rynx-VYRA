package com.rynx.workspace

import android.content.Context
import android.view.MotionEvent
import android.webkit.WebView
import kotlin.math.abs

/** Pull down at the top of the page to reload. Inner scrolling areas do not trigger it. */
internal class PullWebView(context: Context) : WebView(context) {
    var pullEnabled = true
    private var x0 = 0f
    private var y0 = 0f
    private var atTop = false
    private var multi = false

    override fun onOverScrolled(scrollX: Int, scrollY: Int, clampedX: Boolean, clampedY: Boolean) {
        super.onOverScrolled(scrollX, scrollY, clampedX, clampedY)
        if (clampedY && scrollY == 0) atTop = true
    }

    var onPull: ((Float) -> Unit)? = null

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { x0 = event.x; y0 = event.y; atTop = false; multi = false }
        val handled = super.onTouchEvent(event) // reports overscroll first
        val dy = event.y - y0
        val pulling = pullEnabled && atTop && !multi && dy > 0 && abs(event.x - x0) < dy / 2
        val progress = if (pulling) dy / (180 * resources.displayMetrics.density) else 0f
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> { multi = true; onPull?.invoke(0f) }
            MotionEvent.ACTION_MOVE -> onPull?.invoke(progress)
            MotionEvent.ACTION_UP -> {
                onPull?.invoke(0f)
                if (progress >= 1f) reload()
            }
            MotionEvent.ACTION_CANCEL -> onPull?.invoke(0f)
        }
        return handled
    }
}
