package dev.pocketcode.core.skills

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class SkillFilesTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun resolves_file_inside_skill_root() {
        val root = temp.newFolder("skill")
        val file = File(root, "references/guide.md")
        file.parentFile!!.mkdirs()
        file.writeText("guide")
        assertNotNull(SkillFiles.resolve(root, "references/guide.md"))
        assertNull(SkillFiles.resolve(root, "missing.md"))
    }

    @Test
    fun rejects_traversal_and_absolute_paths() {
        val root = temp.newFolder("skill2")
        File(temp.root, "secret.txt").writeText("secret")
        assertNull(SkillFiles.resolve(root, "../secret.txt"))
        assertNull(SkillFiles.resolve(root, "scripts/../../secret.txt"))
        assertNull(SkillFiles.resolve(root, "/etc/hosts"))
        assertNull(SkillFiles.resolve(root, ""))
    }

    @Test
    fun normalizes_backslashes_and_leading_dot_slash() {
        val root = temp.newFolder("skill3")
        val file = File(root, "scripts/a.sh")
        file.parentFile!!.mkdirs()
        file.writeText("echo")
        assertEquals(file.canonicalFile, SkillFiles.resolve(root, "./scripts/a.sh")?.canonicalFile)
        assertEquals(file.canonicalFile, SkillFiles.resolve(root, "scripts\\a.sh")?.canonicalFile)
    }
}
