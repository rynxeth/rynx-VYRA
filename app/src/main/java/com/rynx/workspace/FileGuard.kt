package com.rynx.workspace

import java.io.File
import java.io.RandomAccessFile

/** One writer at a time for a shared file. Every hub is its own process, so a thread lock is not enough. */
internal object FileGuard {
    fun <T> locked(file: File, block: () -> T): T = synchronized(this) {
        // synchronized covers this process (a second FileLock here would throw), the FileLock covers the others.
        RandomAccessFile(File(file.path + ".lock"), "rw").use { handle ->
            handle.channel.lock().use { block() }
        }
    }
}
