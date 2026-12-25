package dev.pocketcode.app.data.db

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class BackupRetentionTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun keeps_only_latest_backups() {
        val dir = temp.newFolder("backups")
        for (i in 1..7) {
            File(dir, "pocketcode-2026010$i-120000-000.db").writeText("db$i")
        }
        File(dir, "other.db").writeText("keep me")

        val deleted = BackupRetention.prune(dir, keep = 3)

        assertEquals(4, deleted.size)
        val remaining = dir.listFiles()!!.map { it.name }.sorted()
        assertEquals(
            listOf(
                "other.db",
                "pocketcode-20260105-120000-000.db",
                "pocketcode-20260106-120000-000.db",
                "pocketcode-20260107-120000-000.db",
            ),
            remaining,
        )
    }

    @Test
    fun nothing_deleted_when_within_limit() {
        val dir = temp.newFolder("backups2")
        File(dir, "pocketcode-1.db").writeText("a")
        File(dir, "pocketcode-2.db").writeText("b")

        assertTrue(BackupRetention.prune(dir, keep = 5).isEmpty())
        assertEquals(2, dir.listFiles()!!.size)
    }

    @Test
    fun non_positive_keep_is_noop() {
        val dir = temp.newFolder("backups3")
        File(dir, "pocketcode-1.db").writeText("a")
        assertTrue(BackupRetention.prune(dir, keep = 0).isEmpty())
        assertEquals(1, dir.listFiles()!!.size)
    }
}
