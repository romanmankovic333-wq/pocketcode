package dev.pocketcode.core.skills

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SkillArchiveTest {
    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun extracts_whole_skill_folder_from_nested_zip() {
        val bytes = zip(
            "perplexity-search/perplexity-search/SKILL.md" to "---\nname: perplexity-search\ndescription: desc\n---\nbody",
            "perplexity-search/perplexity-search/scripts/search.py" to "print(1)",
            "perplexity-search/perplexity-search/references/guide.md" to "guide",
            "__MACOSX/._SKILL.md" to "junk",
        )
        val skills = SkillArchive.readZip(ByteArrayInputStream(bytes), fallbackName = "archive")
        assertEquals(1, skills.size)
        val skill = skills.single()
        assertEquals("perplexity-search", skill.folderName)
        assertEquals(
            setOf("SKILL.md", "scripts/search.py", "references/guide.md"),
            skill.files.keys,
        )
        assertEquals("print(1)", skill.files.getValue("scripts/search.py").toString(Charsets.UTF_8))
    }

    @Test
    fun multiple_skills_in_one_zip() {
        val bytes = zip(
            "pack/alpha/SKILL.md" to "a",
            "pack/beta/SKILL.md" to "b",
            "pack/beta/scripts/b.sh" to "echo b",
        )
        val skills = SkillArchive.readZip(ByteArrayInputStream(bytes), fallbackName = "archive")
        assertEquals(setOf("alpha", "beta"), skills.map { it.folderName }.toSet())
        val beta = skills.first { it.folderName == "beta" }
        assertEquals(setOf("SKILL.md", "scripts/b.sh"), beta.files.keys)
    }

    @Test
    fun skill_at_zip_root_uses_fallback_name() {
        val bytes = zip("SKILL.md" to "root skill", "scripts/x.sh" to "echo x")
        val skills = SkillArchive.readZip(ByteArrayInputStream(bytes), fallbackName = "my-skill.zip")
        assertEquals(1, skills.size)
        assertEquals("my-skill", skills.single().folderName)
        assertEquals(setOf("SKILL.md", "scripts/x.sh"), skills.single().files.keys)
    }

    @Test
    fun zip_without_skill_md_is_error() {
        val bytes = zip("readme.txt" to "no skill")
        assertFailsWith<SkillArchiveException> {
            SkillArchive.readZip(ByteArrayInputStream(bytes), fallbackName = "x")
        }
    }

    @Test
    fun path_traversal_entries_are_skipped() {
        val bytes = zip(
            "skill/SKILL.md" to "ok",
            "../evil.sh" to "bad",
            "/abs/evil.sh" to "bad",
            "skill/../../escape.txt" to "bad",
        )
        val skills = SkillArchive.readZip(ByteArrayInputStream(bytes), fallbackName = "x")
        assertEquals(setOf("SKILL.md"), skills.single().files.keys)
    }

    @Test
    fun total_size_limit_rejects_zip_bomb() {
        val bytes = zip("skill/SKILL.md" to "a".repeat(5000))
        assertFailsWith<SkillArchiveException> {
            SkillArchive.readZip(
                ByteArrayInputStream(bytes),
                fallbackName = "x",
                maxTotalBytes = 4096,
            )
        }
    }
}
