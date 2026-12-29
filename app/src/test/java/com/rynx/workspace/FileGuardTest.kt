package com.rynx.workspace

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import kotlin.concurrent.thread

class FileGuardTest {
    @Test fun noUpdateIsLost() {
        val file = File.createTempFile("guard", ".txt").apply { writeText("0") }
        List(4) {
            thread { repeat(50) { FileGuard.locked(file) { file.writeText((file.readText().toInt() + 1).toString()) } } }
        }.forEach { it.join() }
        assertEquals("200", file.readText())
        file.delete()
        File(file.path + ".lock").delete()
    }
}
