package dev.pocketcode.core.plugins

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PluginArchiveTest {
    private fun zip(files: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, content) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val manifest = """{"name":"demo-plugin","version":"1.2.0","description":"Demo"}"""
    private val mcp = """{"servers":[{"name":"demo-http","transport":"http","url":"https://example.com/mcp","token":"secret","risk":"WRITE"},{"name":"demo-stdio","transport":"stdio","command":"python3 /data/server.py","enabled":false}]}"""
    private val skill = "---\nname: demo-skill\ndescription: Demo skill\n---\nBody"

    @Test
    fun readsZipWithSkillsAndMcp() {
        val pkg = PluginArchive.readZip(
            ByteArrayInputStream(
                zip(
                    mapOf(
                        "plugin.json" to manifest,
                        "mcp.json" to mcp,
                        "skills/demo-skill/SKILL.md" to skill,
                        "skills/demo-skill/scripts/run.sh" to "echo hi",
                    ),
                ),
            ),
            "demo.zip",
        )
        assertEquals("demo-plugin", pkg.manifest.name)
        assertEquals("1.2.0", pkg.manifest.version)
        assertEquals(1, pkg.skills.size)
        assertEquals("demo-skill", pkg.skills.first().folderName)
        assertTrue(pkg.skills.first().files.containsKey("scripts/run.sh"))
        assertEquals(2, pkg.mcpServers.size)
        val http = pkg.mcpServers.first()
        assertEquals("demo-http", http.name)
        assertEquals("secret", http.token)
        assertEquals("http", http.transport)
        val stdio = pkg.mcpServers[1]
        assertEquals("stdio", stdio.transport)
        assertEquals("python3 /data/server.py", stdio.command)
        assertEquals(false, stdio.enabled)
    }

    @Test
    fun readsSingleRootFolder() {
        val pkg = PluginArchive.readZip(
            ByteArrayInputStream(zip(mapOf("demo/plugin.json" to manifest, "demo/skills/s/SKILL.md" to skill))),
            "demo.zip",
        )
        assertEquals("demo-plugin", pkg.manifest.name)
        assertEquals(1, pkg.skills.size)
    }

    @Test
    fun rejectsApkAndDex() {
        val e = assertFailsWith<PluginException> {
            PluginArchive.readZip(
                ByteArrayInputStream(zip(mapOf("plugin.json" to manifest, "skills/s/SKILL.md" to skill, "app.apk" to "x"))),
                "demo.zip",
            )
        }
        assertTrue(e.message!!.contains("apk"))
        assertFailsWith<PluginException> {
            PluginArchive.readZip(
                ByteArrayInputStream(zip(mapOf("plugin.json" to manifest, "classes.dex" to "x"))),
                "demo.zip",
            )
        }
    }

    @Test
    fun rejectsMissingManifestAndInsecureHttp() {
        assertFailsWith<PluginException> {
            PluginArchive.readZip(ByteArrayInputStream(zip(mapOf("skills/s/SKILL.md" to skill))), "demo.zip")
        }
        assertFailsWith<PluginException> {
            PluginArchive.readZip(
                ByteArrayInputStream(
                    zip(
                        mapOf(
                            "plugin.json" to manifest,
                            "mcp.json" to """{"servers":[{"name":"x","url":"http://evil.example/mcp"}]}""",
                        ),
                    ),
                ),
                "demo.zip",
            )
        }
    }

    @Test
    fun stableHashAndFolderRead() {
        val dir = Files.createTempDirectory("plugin-test").toFile()
        try {
            File(dir, "plugin.json").writeText(manifest)
            File(dir, "skills/s").mkdirs()
            File(dir, "skills/s/SKILL.md").writeText(skill)
            File(dir, "mcp.json").writeText(mcp)
            val pkg = PluginArchive.readDirectory(dir)
            assertEquals(pkg.sha256, PluginArchive.readDirectory(dir).sha256)
            assertEquals(1, pkg.skills.size)
            assertEquals(2, pkg.mcpServers.size)
        } finally {
            dir.deleteRecursively()
        }
    }
}
