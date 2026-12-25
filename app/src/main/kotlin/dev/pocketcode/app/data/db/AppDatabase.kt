package dev.pocketcode.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ProviderEntity::class, SessionEntity::class, MessageEntity::class, McpServerEntity::class],
    version = 5,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun providerDao(): ProviderDao
    abstract fun chatDao(): ChatDao
    abstract fun mcpDao(): McpDao

    companion object {
        const val VERSION = 5

        /** v2: флаг vision у провайдера. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE providers ADD COLUMN vision INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v3: вложения сообщений. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN attachmentsJson TEXT NOT NULL DEFAULT '[]'")
            }
        }

        /** v4: MCP-серверы. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `mcp_servers` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `url` TEXT NOT NULL, " +
                        "`transport` TEXT NOT NULL, `authHeader` TEXT, `tokenEncrypted` TEXT, " +
                        "`enabled` INTEGER NOT NULL, `timeoutSeconds` INTEGER NOT NULL, " +
                        "`risk` TEXT NOT NULL, PRIMARY KEY(`id`))",
                )
            }
        }

        /** v5: команда для STDIO MCP. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE mcp_servers ADD COLUMN command TEXT")
            }
        }
    }
}
