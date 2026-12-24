package dev.pocketcode.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import dev.pocketcode.app.data.ChatRepository
import dev.pocketcode.app.data.ProviderRepository
import dev.pocketcode.app.data.db.AppDatabase
import dev.pocketcode.app.data.settings.KeyCipher
import dev.pocketcode.app.data.settings.SettingsStore
import okhttp3.OkHttpClient

class PocketCodeApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase by lazy {
        Room.databaseBuilder(appContext, AppDatabase::class.java, "pocketcode.db").build()
    }

    val keyCipher: KeyCipher by lazy { KeyCipher() }

    val settingsStore: SettingsStore by lazy { SettingsStore(appContext) }

    val providerRepository: ProviderRepository by lazy {
        ProviderRepository(database.providerDao(), keyCipher, settingsStore)
    }

    val chatRepository: ChatRepository by lazy {
        ChatRepository(database.chatDao())
    }

    val okHttpClient: OkHttpClient by lazy { OkHttpClient() }
}
