package dev.pocketcode.app.data.db

import java.io.File

/** Оставляет только последние [keep] резервных копий вида `pocketcode-*.db`. */
object BackupRetention {
    fun prune(dir: File, keep: Int): List<File> {
        if (keep <= 0) return emptyList()
        val backups = dir.listFiles { file ->
            file.isFile && file.name.startsWith("pocketcode-") && file.name.endsWith(".db")
        }?.sortedBy { it.name } ?: return emptyList()
        val excess = backups.size - keep
        if (excess <= 0) return emptyList()
        return backups.take(excess).filter { it.delete() }
    }
}
