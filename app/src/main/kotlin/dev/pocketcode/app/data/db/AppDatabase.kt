package dev.pocketcode.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [ProviderEntity::class, SessionEntity::class, MessageEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun providerDao(): ProviderDao
    abstract fun chatDao(): ChatDao
}
