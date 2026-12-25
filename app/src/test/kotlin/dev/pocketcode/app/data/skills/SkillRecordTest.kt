package dev.pocketcode.app.data.skills

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SkillRecordTest {
    @Test
    fun record_roundtrip_with_generated_serializer() {
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        val record = SkillRecord(
            trusted = true,
            enabled = true,
            sha256 = "abc123",
            source = "/files/skills/demo/SKILL.md",
            updatedAt = 1_700_000_000_000L,
        )
        val encoded = json.encodeToString(record)
        val decoded = json.decodeFromString<SkillRecord>(encoded)
        assertEquals(record, decoded)
    }
}
