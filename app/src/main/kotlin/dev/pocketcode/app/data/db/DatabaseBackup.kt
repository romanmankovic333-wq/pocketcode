package dev.pocketcode.app.data.db

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DatabaseBackup(
    private val dbFile: File,
    private val backupDir: File,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val keep: Int = 5,
) {
    /** Делает копию, только если существующая БД старше целевой версии схемы. */
    fun backupIfNeeded(targetVersion: Int): File? {
        if (!dbFile.exists()) return null
        val current = readVersion() ?: return null
        if (current >= targetVersion) return null
        return backup()
    }

    fun backup(): File? {
        if (!dbFile.exists()) return null
        if (!backupDir.exists() && !backupDir.mkdirs()) return null
        checkpoint()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date(now()))
        val target = File(backupDir, "pocketcode-$stamp.db")
        val tmp = File(backupDir, "pocketcode-$stamp.db.tmp")
        return try {
            dbFile.inputStream().use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return null
            }
            BackupRetention.prune(backupDir, keep)
            target
        } catch (e: IOException) {
            tmp.delete()
            null
        }
    }

    private fun readVersion(): Int? {
        val db = try {
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        } catch (e: Exception) {
            try {
                SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            } catch (readOnlyError: Exception) {
                return null
            }
        }
        return try {
            db.version
        } catch (e: Exception) {
            null
        } finally {
            db.close()
        }
    }

    private fun checkpoint() {
        val db = try {
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        } catch (e: Exception) {
            return
        }
        try {
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { cursor ->
                cursor.moveToFirst()
            }
        } catch (e: Exception) {
            // Копируем как есть: checkpoint — лучшая попытка.
        } finally {
            db.close()
        }
    }
}
