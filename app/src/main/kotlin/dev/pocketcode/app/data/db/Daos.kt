package dev.pocketcode.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProviderDao {
    @Query("SELECT * FROM providers ORDER BY name") fun observeAll(): Flow<List<ProviderEntity>>
    @Query("SELECT * FROM providers WHERE id = :id") suspend fun get(id: String): ProviderEntity?
    @Query("SELECT * FROM providers ORDER BY name LIMIT 1") suspend fun first(): ProviderEntity?
    @Upsert suspend fun upsert(provider: ProviderEntity)
    @Query("DELETE FROM providers WHERE id = :id") suspend fun delete(id: String)
}

@Dao
interface McpDao {
    @Query("SELECT * FROM mcp_servers ORDER BY name") fun observeAll(): Flow<List<McpServerEntity>>
    @Query("SELECT * FROM mcp_servers") suspend fun getAll(): List<McpServerEntity>
    @Query("SELECT * FROM mcp_servers WHERE id = :id") suspend fun get(id: String): McpServerEntity?
    @Upsert suspend fun upsert(server: McpServerEntity)
    @Query("DELETE FROM mcp_servers WHERE id = :id") suspend fun delete(id: String)
    @Query("UPDATE mcp_servers SET enabled = :enabled WHERE id = :id") suspend fun setEnabled(id: String, enabled: Boolean)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM sessions ORDER BY updatedAt DESC") fun observeSessions(): Flow<List<SessionEntity>>
    @Query("SELECT DISTINCT workspacePath FROM sessions") suspend fun workspacePaths(): List<String>
    @Query("SELECT * FROM sessions WHERE id = :id") fun observeSession(id: String): Flow<SessionEntity?>
    @Query("SELECT * FROM sessions WHERE id = :id") suspend fun session(id: String): SessionEntity?
    @Insert suspend fun insertSession(session: SessionEntity)
    @Query("UPDATE sessions SET title = :title WHERE id = :id") suspend fun rename(id: String, title: String)
    @Query("DELETE FROM sessions WHERE id = :id") suspend fun deleteSession(id: String)
    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY seq") fun observeMessages(sessionId: String): Flow<List<MessageEntity>>
    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY seq") suspend fun messages(sessionId: String): List<MessageEntity>
    @Query("SELECT COALESCE(MAX(seq), -1) + 1 FROM messages WHERE sessionId = :sessionId") suspend fun nextSeq(sessionId: String): Int
    @Insert suspend fun insertMessage(message: MessageEntity)
    @Query("UPDATE sessions SET updatedAt = :at, promptTokens = promptTokens + :prompt, completionTokens = completionTokens + :completion, cachedTokens = cachedTokens + :cached WHERE id = :id")
    suspend fun touch(id: String, at: Long, prompt: Int, completion: Int, cached: Int)

    @Transaction
    suspend fun append(message: MessageEntity) {
        insertMessage(message.copy(seq = nextSeq(message.sessionId)))
        touch(
            message.sessionId,
            message.createdAt,
            message.promptTokens ?: 0,
            message.completionTokens ?: 0,
            message.cachedTokens ?: 0,
        )
    }
}
