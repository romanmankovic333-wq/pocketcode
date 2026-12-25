package dev.pocketcode.core.skills

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class SkillRegistryTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun skillFile(root: File, folder: String, name: String, description: String, body: String): File {
        val dir = File(root, folder)
        dir.mkdirs()
        return File(dir, "SKILL.md").apply {
            writeText("---\nname: $name\ndescription: $description\n---\n$body")
        }
    }

    @Test
    fun scans_valid_skills_and_skips_junk() = runTest {
        val root = temp.newFolder("skills")
        skillFile(root, "a", "alpha", "desc A", "body A")
        skillFile(root, "b", "beta", "desc B", "body B")
        File(root, "not-a-skill").mkdirs()
        val skills = SkillRegistry(listOf(root)).scan()
        assertEquals(listOf("alpha", "beta"), skills.map { it.name }.sorted())
        assertTrue(skills.all { it.isValid })
    }

    @Test
    fun first_root_wins_for_duplicate_name() = runTest {
        val first = temp.newFolder("first")
        val second = temp.newFolder("second")
        skillFile(first, "one", "same", "from first", "body first")
        skillFile(second, "two", "same", "from second", "body second")
        val skills = SkillRegistry(listOf(first, second)).scan()
        assertEquals(1, skills.size)
        assertEquals("from first", skills.first().description)
    }

    @Test
    fun missing_root_gives_empty_list() = runTest {
        val missing = File(temp.root, "nope")
        assertTrue(SkillRegistry(listOf(missing)).scan().isEmpty())
    }

    @Test
    fun respects_max_skills_limit() = runTest {
        val root = temp.newFolder("many")
        for (i in 1..5) skillFile(root, "s$i", "skill-$i", "desc $i", "body $i")
        val skills = SkillRegistry(listOf(root), maxSkills = 3).scan()
        assertEquals(3, skills.size)
    }

    @Test
    fun keeps_invalid_skill_marked() = runTest {
        val root = temp.newFolder("invalid")
        val dir = File(root, "broken")
        dir.mkdirs()
        File(dir, "SKILL.md").writeText("no frontmatter")
        val skills = SkillRegistry(listOf(root)).scan()
        assertEquals(1, skills.size)
        assertTrue(!skills.first().isValid)
    }

    @Test
    fun includes_whole_directory_and_hash_covers_all_files() = runTest {
        val root = temp.newFolder("multi")
        val dir = File(root, "perplexity-search")
        dir.mkdirs()
        File(dir, "SKILL.md").writeText("---\nname: perplexity-search\ndescription: desc\n---\nbody")
        File(dir, "scripts").mkdirs()
        File(dir, "references").mkdirs()
        val script = File(dir, "scripts/search.py").apply { writeText("print(1)") }
        File(dir, "references/guide.md").writeText("guide")
        File(dir, "__MACOSX").mkdirs()
        File(dir, "__MACOSX/junk").writeText("junk")

        val first = SkillRegistry(listOf(root)).scan().single()
        assertTrue(first.isValid)
        assertEquals(
            listOf("SKILL.md", "references/guide.md", "scripts/search.py"),
            first.files.sorted(),
        )
        assertTrue(first.files.none { it.contains("__MACOSX") })

        script.writeText("print(2)")
        val second = SkillRegistry(listOf(root)).scan().single()
        assertTrue(first.sha256 != second.sha256)
    }

    @Test
    fun oversized_skill_is_marked_invalid() = runTest {
        val root = temp.newFolder("big")
        val dir = File(root, "big-skill")
        dir.mkdirs()
        File(dir, "SKILL.md").writeText("---\nname: big-skill\ndescription: desc\n---\nbody")
        File(dir, "blob.bin").writeBytes(ByteArray(6 * 1024 * 1024))
        val skill = SkillRegistry(listOf(root)).scan().single()
        assertFalse(skill.isValid)
        assertTrue(skill.error.orEmpty().contains("большой"), skill.error.orEmpty())
    }
}
