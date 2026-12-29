package com.rynx.workspace

import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.format.Formatter
import java.io.File

/** Where downloads go. Falls back to internal storage whenever the SD card is missing. */
internal object SaveLocation {
    const val KEY = "save_to"
    const val INTERNAL = "Internal storage"
    const val SD = "SD card"

    /** The app's own Downloads folder on a mounted SD card. Android lets DownloadManager write only here. */
    private fun sdDir(context: Context): File? =
        context.getExternalFilesDirs(Environment.DIRECTORY_DOWNLOADS).filterNotNull().firstOrNull {
            Environment.isExternalStorageRemovable(it) &&
                Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED
        }

    fun options(context: Context) = if (sdDir(context) != null) listOf(INTERNAL, SD) else listOf(INTERNAL)

    fun current(context: Context, settings: Settings) =
        if (settings.string(KEY, INTERNAL) == SD && sdDir(context) != null) SD else INTERNAL

    fun describe(context: Context, settings: Settings): String {
        val sd = current(context, settings) == SD
        val dir = if (sd) sdDir(context)!! else Environment.getExternalStorageDirectory()
        return "${if (sd) SD else INTERNAL} · ${Formatter.formatShortFileSize(context, dir.usableSpace)} free"
    }

    /** A new file on the SD card that does not overwrite one, or null when saving internally. */
    fun sdFile(context: Context, settings: Settings, name: String): File? {
        if (current(context, settings) != SD) return null
        val dir = sdDir(context) ?: return null
        val file = File(dir, name)
        return if (file.exists()) File(dir, "${System.currentTimeMillis()}-$name") else file
    }

    /** MediaStore volume of the SD card (Android 10+), for files the page itself hands over. */
    fun sdVolume(context: Context, settings: Settings): String? {
        if (Build.VERSION.SDK_INT < 29 || current(context, settings) != SD) return null
        return MediaStore.getExternalVolumeNames(context)
            .firstOrNull { it != MediaStore.VOLUME_EXTERNAL_PRIMARY }
    }
}
