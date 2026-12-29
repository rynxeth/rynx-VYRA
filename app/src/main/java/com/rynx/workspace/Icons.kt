package com.rynx.workspace

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Site icons from Google's favicon service, cached on the phone.
 * Only the site's host name is sent, without any hub cookies.
 */
internal object Icons {
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    /** Google products for which the favicon service gives the plain "G": their own product icons. */
    private val OWN = mapOf(
        "mail.google.com" to "https://ssl.gstatic.com/images/branding/product/2x/gmail_2020q4_48dp.png",
        "drive.google.com" to "https://ssl.gstatic.com/images/branding/product/2x/drive_2020q4_48dp.png"
    )

    private fun fetch(address: String): ByteArray? = runCatching {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 6000
        connection.readTimeout = 6000
        try {
            if (connection.responseCode == 200) connection.inputStream.use { it.readBytes() } else null
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    /** Some icons come on a solid white square. Those are redrawn on a white disc. */
    private fun rounded(icon: Bitmap): Bitmap {
        val right = icon.width - 1
        val bottom = icon.height - 1
        val boxed = listOf(icon.getPixel(0, 0), icon.getPixel(right, 0), icon.getPixel(0, bottom), icon.getPixel(right, bottom))
            .all { Color.alpha(it) > 240 && Color.red(it) > 235 && Color.green(it) > 235 && Color.blue(it) > 235 }
        if (!boxed) return icon
        val size = 128
        val disc = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(disc)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.color = Color.WHITE
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        val inset = size * 0.11f
        // Draws only where the disc already is, so the square's corners do not stick out.
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
        canvas.drawBitmap(icon, null, RectF(inset, inset, size - inset, size - inset), paint)
        return disc
    }

    fun load(context: Context, url: String, view: ImageView, onShown: () -> Unit) {
        val host = Uri.parse(url).host ?: return
        val own = OWN[host]
        // another file name for these, so the "G" saved by an older version is not shown again
        val file = File(context.cacheDir, if (own == null) "icon_$host" else "icon2_$host")
        BitmapFactory.decodeFile(file.path)?.let {
            view.setImageBitmap(rounded(it))
            onShown()
            return
        }
        pool.execute {
            val exact = own?.let(::fetch)
            val bytes = exact ?: fetch("https://www.google.com/s2/favicons?sz=128&domain=" + Uri.encode(host)) ?: return@execute
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let(::rounded) ?: return@execute
            // the fallback "G" is not saved for these: the own icon is tried again next time
            if (own == null || exact != null) runCatching { file.writeBytes(bytes) }
            main.post {
                view.setImageBitmap(bitmap)
                view.alpha = 0f
                view.animate().alpha(1f).setDuration(150).start()
                onShown()
            }
        }
    }
}
