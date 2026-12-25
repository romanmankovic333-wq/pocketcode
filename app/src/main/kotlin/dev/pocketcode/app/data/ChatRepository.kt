package dev.pocketcode.app.data

import dev.pocketcode.app.data.db.ChatDao
import dev.pocketcode.app.data.db.MessageEntity
import dev.pocketcode.app.data.db.SessionEntity
import dev.pocketcode.app.data.db.toEntity
import dev.pocketcode.app.data.db.toModel
import dev.pocketcode.core.agent.ChatStore
import dev.pocketcode.core.agent.SessionInfo
import dev.pocketcode.core.model.ChatMessage
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ChatRepository(
    private val chatDao: ChatDao,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val now: () -> Long = { System.currentTimeMillis() },
) : ChatStore {

    fun observeSessions(): Flow<List<SessionEntity>> = chatDao.observeSessions()

    suspend fun workspacePaths(): List<String> = chatDao.workspacePaths()

    fun observeSession(id: String): Flow<SessionEntity?> = chatDao.observeSession(id)

    fun observeMessages(id: String): Flow<List<ChatMessage>> =
        chatDao.observeMessages(id).map { entities -> entities.map { it.toModel() } }

    suspend fun createSession(workspacePath: String, providerId: String?): String {
        val id = newId()
        val time = now()
        chatDao.insertSession(
            SessionEntity(
                id = id,
                title = "Новый чат",
                workspacePath = workspacePath,
                providerId = providerId,
                createdAt = time,
                updatedAt = time,
            ),
        )
        return id
    }

    suspend fun deleteSession(id: String) {
        chatDao.deleteSession(id)
    }

    override suspend fun session(id: String): SessionInfo? {
        val entity = chatDao.session(id) ?: return null
        return SessionInfo(
            id = entity.id,
            title = entity.title,
            workspacePath = entity.workspacePath,
            providerId = entity.providerId,
        )
    }

    override suspend fun messages(sessionId: String): List<ChatMessage> =
        chatDao.messages(sessionId).map(MessageEntity::toModel)

    override suspend fun append(sessionId: String, message: ChatMessage) {
        chatDao.append(message.toEntity(sessionId))
    }

    override suspend fun rename(sessionId: String, title: String) {
        chatDao.rename(sessionId, title)
    }
}
