package dev.pocketcode.core.tools

import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PathGuardTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun relative_ok() {
        val ws = temp.newFolder("ws")
        val file = File(ws, "a.txt")
        file.writeText("x")
        assertEquals(file.canonicalFile, resolveInside(ws, "a.txt"))
    }

    @Test
    fun absolute_inside_ok() {
        val ws = temp.newFolder("ws")
        val file = File(ws, "sub/b.txt")
        file.parentFile.mkdirs()
        file.writeText("x")
        assertEquals(file.canonicalFile, resolveInside(ws, file.absolutePath))
    }

    @Test
    fun dotdot_rejected() {
        val ws = temp.newFolder("ws")
        val error = assertFailsWith<ToolArgumentException> { resolveInside(ws, "../x") }
        assertTrue(error.message.orEmpty().contains("Путь вне рабочей папки: ../x"))
    }

    @Test
    fun sibling_with_same_prefix_rejected() {
        val a = temp.newFolder("a")
        val ab = temp.newFolder("ab")
        File(ab, "file.txt").writeText("x")
        assertFailsWith<ToolArgumentException> { resolveInside(a, "../ab/file.txt") }
    }

    @Test
    fun symlink_outside_rejected() {
        val outside = temp.newFolder("outside")
        File(outside, "secret.txt").writeText("x")
        val ws = temp.newFolder("ws")
        Files.createSymbolicLink(File(ws, "link").toPath(), outside.toPath())
        assertFailsWith<ToolArgumentException> { resolveInside(ws, "link/secret.txt") }
    }
}
